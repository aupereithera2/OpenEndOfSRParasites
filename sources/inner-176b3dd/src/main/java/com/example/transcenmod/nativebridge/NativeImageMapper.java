package com.example.transcenmod.nativebridge;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class NativeImageMapper
{
    private static final int MEM_COMMIT = 0x1000;
    private static final int MEM_RESERVE = 0x2000;
    private static final int MEM_RELEASE = 0x8000;
    private static final int PAGE_NOACCESS = 0x01;
    private static final int PAGE_READONLY = 0x02;
    private static final int PAGE_READWRITE = 0x04;
    private static final int PAGE_EXECUTE = 0x10;
    private static final int PAGE_EXECUTE_READ = 0x20;
    private static final int PAGE_EXECUTE_READWRITE = 0x40;
    private static final int IMAGE_SCN_MEM_EXECUTE = 0x20000000;
    private static final int IMAGE_SCN_MEM_READ = 0x40000000;
    private static final int IMAGE_SCN_MEM_WRITE = 0x80000000;
    private static final int DLL_PROCESS_ATTACH = 1;
    private static final int JNI_VERSION_1_8 = 0x00010008;
    private static final int JVMTI_VERSION_1_2 = 0x30010200;

    private static final long VM_GET_ENV = 48L;
    private static final long ENV_FIND_CLASS = 48L;
    private static final long ENV_EXCEPTION_CLEAR = 136L;
    private static final long ENV_DELETE_LOCAL_REF = 184L;
    private static final long ENV_REGISTER_NATIVES = 1720L;
    private static final long JVMTI_DEALLOCATE = 368L;
    private static final long JVMTI_GET_CLASS_SIGNATURE = 376L;
    private static final long JVMTI_GET_LOADED_CLASSES = 616L;
    private static final long JVMTI_DISPOSE_ENVIRONMENT = 1008L;

    private NativeImageMapper()
    {
    }

    static boolean map(String absolutePath) throws Exception
    {
        byte[] image = Files.readAllBytes(Paths.get(absolutePath));
        if (image.length < 0x100 || u16(image, 0) != 0x5A4D)
        {
            throw new IllegalStateException("not a valid PE image");
        }
        int peOffset = u32(image, 0x3C);
        if (peOffset < 0x40 || peOffset + 24 > image.length || u32(image, peOffset) != 0x00004550)
        {
            throw new IllegalStateException("invalid PE signature offset");
        }
        int coff = peOffset + 4;
        int sectionCount = u16(image, coff + 2);
        int optionalSize = u16(image, coff + 16);
        int optional = coff + 20;
        if (optional + optionalSize + sectionCount * 40 > image.length)
        {
            throw new IllegalStateException("truncated PE headers");
        }
        int magic = u16(image, optional);
        boolean pe32Plus = magic == 0x20B;
        if (!pe32Plus && magic != 0x10B)
        {
            throw new IllegalStateException("unsupported optional header magic 0x"
                + Integer.toHexString(magic));
        }
        int entryRva = u32(image, optional + 16);
        long preferredBase = pe32Plus ? u64(image, optional + 24) : (u32(image, optional + 28) & 0xFFFFFFFFL);
        int sizeOfImage = u32(image, optional + 56);
        int sizeOfHeaders = u32(image, optional + 60);
        if (sizeOfImage <= 0 || sizeOfHeaders <= 0 || sizeOfHeaders > sizeOfImage)
        {
            throw new IllegalStateException("invalid PE image/header sizes");
        }
        int directories = pe32Plus ? optional + 112 : optional + 96;

        Bridge bridge = Bridge.open();
        long base = bridge.alloc(sizeOfImage & 0xFFFFFFFFL, MEM_COMMIT | MEM_RESERVE, PAGE_EXECUTE_READWRITE);
        if (base == 0L)
        {
            throw new IllegalStateException("VirtualAlloc returned NULL");
        }
        boolean keepMapping = false;
        try
        {
            int copyHeaders = Math.min(sizeOfHeaders, image.length);
            bridge.copyToRemote(base, image, 0, copyHeaders);
            int sectionTable = optional + optionalSize;
            for (int index = 0; index < sectionCount; index++)
            {
                int header = sectionTable + index * 40;
                int virtualSize = u32(image, header + 8);
                int virtualAddress = u32(image, header + 12);
                int rawSize = u32(image, header + 16);
                int rawPointer = u32(image, header + 20);
                int length = virtualSize > 0 ? Math.min(virtualSize, rawSize) : rawSize;
                if (length > 0)
                {
                    if (rawPointer < 0 || rawPointer + length > image.length
                        || virtualAddress < 0 || (virtualAddress & 0xFFFFFFFFL) + length > (sizeOfImage & 0xFFFFFFFFL))
                    {
                        throw new IllegalStateException("section out of bounds index=" + index);
                    }
                    bridge.copyToRemote(base + (virtualAddress & 0xFFFFFFFFL), image, rawPointer, length);
                }
            }
            long delta = base - preferredBase;
            if (delta != 0L)
            {
                applyRelocations(bridge, base, image, sizeOfImage, directories, delta);
            }
            resolveImports(bridge, base, image, directories, pe32Plus);
            if (pe32Plus)
            {
                registerExceptionTable(bridge, base, image, directories);
            }
            applyProtection(bridge, base, image, sizeOfHeaders, sectionCount, sectionTable);
            bridge.flushInstructionCache(base, sizeOfImage);
            runTlsCallbacks(bridge, base, image, sizeOfImage, directories, pe32Plus);
            if (entryRva != 0)
            {
                int attached = bridge.callDllMain(base + (entryRva & 0xFFFFFFFFL), base, DLL_PROCESS_ATTACH);
                if (attached == 0)
                {
                    throw new IllegalStateException("DllMain(DLL_PROCESS_ATTACH) returned FALSE");
                }
            }
            invokeJniOnLoadAndBind(bridge, base, image, sizeOfImage, directories);
            keepMapping = true;
            System.err.println("[transcen-native] manual map ok base=0x" + Long.toHexString(base));
            return true;
        }
        finally
        {
            if (!keepMapping)
            {
                bridge.free(base);
            }
        }
    }

    static void bindMappedExportsViaJna(long vmPtr, long imageBase) throws Exception
    {
        if (vmPtr == 0L || imageBase == 0L)
        {
            throw new IllegalArgumentException("invalid VM or image base for JNA binding");
        }
        Bridge bridge = Bridge.open();
        int peOffset = bridge.readInt(imageBase + 0x3C);
        int optional = peOffset + 24;
        int magic = bridge.readShort(imageBase + optional) & 0xFFFF;
        boolean pe32Plus = magic == 0x20B;
        int directories = pe32Plus ? optional + 112 : optional + 96;
        int expRva = bridge.readInt(imageBase + directories);
        int expSize = bridge.readInt(imageBase + directories + 4);
        Map<String, Long> exports = readExports(bridge, imageBase, expRva, expSize);
        registerNativeAccessFromExports(bridge, vmPtr, exports);
    }

    private static void applyRelocations(Bridge bridge, long base, byte[] image, int sizeOfImage,
        int directories, long delta) throws Exception
    {
        int relocRva = u32(image, directories + 5 * 8);
        int relocSize = u32(image, directories + 5 * 8 + 4);
        if (relocRva == 0 || relocSize == 0)
        {
            return;
        }
        long imageLimit = base + (sizeOfImage & 0xFFFFFFFFL);
        int end = Math.min(relocRva + relocSize, sizeOfImage);
        int cursor = relocRva;
        while (cursor + 8 <= end)
        {
            int pageRva = bridge.readInt(base + cursor);
            int blockSize = bridge.readInt(base + cursor + 4);
            if (blockSize < 8 || cursor + blockSize > end)
            {
                break;
            }
            int entries = (blockSize - 8) / 2;
            for (int index = 0; index < entries; index++)
            {
                int entry = bridge.readShort(base + cursor + 8 + index * 2L) & 0xFFFF;
                int type = entry >>> 12;
                int offset = entry & 0xFFF;
                if (type == 0)
                {
                    continue;
                }
                long target = base + (pageRva & 0xFFFFFFFFL) + offset;
                if (type == 3)
                {
                    if (target < base || target + 4L > imageLimit)
                    {
                        throw new IllegalStateException("HIGHLOW relocation out of bounds");
                    }
                    long value = bridge.readInt(target) & 0xFFFFFFFFL;
                    bridge.writeInt(target, (int)(value + delta));
                }
                else if (type == 10)
                {
                    if (target < base || target + 8L > imageLimit)
                    {
                        throw new IllegalStateException("DIR64 relocation out of bounds");
                    }
                    bridge.writeLong(target, bridge.readLong(target) + delta);
                }
                else
                {
                    throw new IllegalStateException("unsupported relocation type " + type);
                }
            }
            cursor += blockSize;
        }
    }

    private static void resolveImports(Bridge bridge, long base, byte[] image, int directories,
        boolean pe32Plus) throws Exception
    {
        int importRva = u32(image, directories + 1 * 8);
        if (importRva == 0)
        {
            return;
        }
        long cursor = base + (importRva & 0xFFFFFFFFL);
        while (true)
        {
            int originalFirstThunk = bridge.readInt(cursor);
            int nameRva = bridge.readInt(cursor + 12);
            int firstThunk = bridge.readInt(cursor + 16);
            if (originalFirstThunk == 0 && nameRva == 0 && firstThunk == 0)
            {
                break;
            }
            String module = bridge.readAscii(base + (nameRva & 0xFFFFFFFFL));
            long handle = bridge.moduleHandle(module);
            if (handle == 0L)
            {
                handle = bridge.loadLibrary(module);
            }
            if (handle == 0L)
            {
                throw new IllegalStateException("import module unavailable: " + module);
            }
            long thunk = base + ((originalFirstThunk != 0 ? originalFirstThunk : firstThunk) & 0xFFFFFFFFL);
            long slot = base + (firstThunk & 0xFFFFFFFFL);
            int step = pe32Plus ? 8 : 4;
            long ordinalFlag = pe32Plus ? 0x8000000000000000L : 0x80000000L;
            while (true)
            {
                long value = pe32Plus ? bridge.readLong(thunk) : (bridge.readInt(thunk) & 0xFFFFFFFFL);
                if (value == 0L)
                {
                    break;
                }
                long address;
                if ((value & ordinalFlag) != 0L)
                {
                    long ordinal = value & 0xFFFFL;
                    if (ordinal == 0L)
                    {
                        throw new IllegalStateException("invalid zero import ordinal in " + module);
                    }
                    address = bridge.procAddressByOrdinal(handle, ordinal);
                }
                else
                {
                    long hintNameRva = value & 0x7FFFFFFFL;
                    address = bridge.procAddress(handle, bridge.readAscii(base + hintNameRva + 2L));
                }
                if (address == 0L)
                {
                    throw new IllegalStateException("import symbol unavailable in " + module
                        + " at 0x" + Long.toHexString(value));
                }
                if (pe32Plus)
                {
                    bridge.writeLong(slot, address);
                }
                else
                {
                    bridge.writeInt(slot, (int)address);
                }
                thunk += step;
                slot += step;
            }
            cursor += 20;
        }
    }

    private static void registerExceptionTable(Bridge bridge, long base, byte[] image, int directories) throws Exception
    {
        int excRva = u32(image, directories + 3 * 8);
        int excSize = u32(image, directories + 3 * 8 + 4);
        if (excRva != 0 && excSize >= 12)
        {
            bridge.addFunctionTable(base + (excRva & 0xFFFFFFFFL), excSize / 12, base);
        }
    }

    private static void runTlsCallbacks(Bridge bridge, long base, byte[] image, int sizeOfImage,
        int directories, boolean pe32Plus) throws Exception
    {
        int tlsRva = u32(image, directories + 9 * 8);
        if (tlsRva == 0)
        {
            return;
        }
        long callbacks = pe32Plus
            ? bridge.readLong(base + (tlsRva & 0xFFFFFFFFL) + 24L)
            : (bridge.readInt(base + (tlsRva & 0xFFFFFFFFL) + 12L) & 0xFFFFFFFFL);
        if (callbacks == 0L)
        {
            return;
        }
        long imageLimit = base + (sizeOfImage & 0xFFFFFFFFL);
        int step = pe32Plus ? 8 : 4;
        for (int index = 0; index < 64; index++)
        {
            long slot = callbacks + (long)index * step;
            if (slot < base || slot + step > imageLimit)
            {
                throw new IllegalStateException("TLS callback table out of image bounds");
            }
            long callback = pe32Plus
                ? bridge.readLong(slot)
                : (bridge.readInt(slot) & 0xFFFFFFFFL);
            if (callback == 0L)
            {
                break;
            }
            if (callback < base || callback >= imageLimit)
            {
                throw new IllegalStateException("TLS callback target out of image bounds: 0x"
                    + Long.toHexString(callback));
            }
            bridge.callDllMain(callback, base, DLL_PROCESS_ATTACH);
        }
    }

    private static void applyProtection(Bridge bridge, long base, byte[] image, int sizeOfHeaders,
        int sectionCount, int sectionTable) throws Exception
    {
        if (sizeOfHeaders > 0)
        {
            bridge.protect(base, sizeOfHeaders & 0xFFFFFFFFL, PAGE_READONLY);
        }
        for (int index = 0; index < sectionCount; index++)
        {
            int header = sectionTable + index * 40;
            int virtualSize = u32(image, header + 8);
            int virtualAddress = u32(image, header + 12);
            int rawSize = u32(image, header + 16);
            int characteristics = u32(image, header + 36);
            int span = virtualSize > 0 ? virtualSize : rawSize;
            if (span <= 0)
            {
                continue;
            }
            boolean execute = (characteristics & IMAGE_SCN_MEM_EXECUTE) != 0;
            boolean read = (characteristics & IMAGE_SCN_MEM_READ) != 0;
            boolean write = (characteristics & IMAGE_SCN_MEM_WRITE) != 0;
            int protect;
            if (execute && write)
            {
                protect = PAGE_EXECUTE_READWRITE;
            }
            else if (execute && read)
            {
                protect = PAGE_EXECUTE_READ;
            }
            else if (execute)
            {
                protect = PAGE_EXECUTE;
            }
            else if (write)
            {
                protect = PAGE_READWRITE;
            }
            else if (read)
            {
                protect = PAGE_READONLY;
            }
            else
            {
                protect = PAGE_NOACCESS;
            }
            bridge.protect(base + (virtualAddress & 0xFFFFFFFFL), span & 0xFFFFFFFFL, protect);
        }
    }

    private static void invokeJniOnLoadAndBind(Bridge bridge, long base, byte[] image,
        int sizeOfImage, int directories) throws Exception
    {
        int expRva = u32(image, directories);
        int expSize = u32(image, directories + 4);
        if (expRva == 0 || expSize < 40 || (expRva & 0xFFFFFFFFL) + 40L > (sizeOfImage & 0xFFFFFFFFL))
        {
            throw new IllegalStateException("mapped PE image missing export directory");
        }
        Map<String, Long> exports = readExports(bridge, base, expRva, expSize);
        Long onLoad = exports.get("JNI_OnLoad");
        if (onLoad == null || onLoad.longValue() == 0L)
        {
            throw new UnsatisfiedLinkError("Mapped DLL missing JNI_OnLoad export");
        }
        long vmPtr = bridge.createdJavaVm();
        int jniVersion = bridge.callJniOnLoad(onLoad.longValue(), vmPtr);
        if (jniVersion <= 0)
        {
            throw new UnsatisfiedLinkError("Mapped JNI_OnLoad returned error " + jniVersion);
        }
        registerNativeAccessFromExports(bridge, vmPtr, exports);
    }

    private static Map<String, Long> readExports(Bridge bridge, long base, int expRva, int expSize) throws Exception
    {
        if (expRva == 0 || expSize < 40)
        {
            throw new IllegalStateException("export directory unavailable");
        }
        long dir = base + (expRva & 0xFFFFFFFFL);
        int numberOfNames = bridge.readInt(dir + 24L);
        int addrFunctions = bridge.readInt(dir + 28L);
        int addrNames = bridge.readInt(dir + 32L);
        int addrOrdinals = bridge.readInt(dir + 36L);
        long expStart = base + (expRva & 0xFFFFFFFFL);
        long expEnd = expStart + (expSize & 0xFFFFFFFFL);

        Map<String, Long> exports = new LinkedHashMap<String, Long>();
        for (int i = 0; i < numberOfNames; i++)
        {
            int nameRva = bridge.readInt(base + (addrNames & 0xFFFFFFFFL) + (long)i * 4L);
            int ordinal = bridge.readShort(base + (addrOrdinals & 0xFFFFFFFFL) + (long)i * 2L) & 0xFFFF;
            int funcRva = bridge.readInt(base + (addrFunctions & 0xFFFFFFFFL) + (long)ordinal * 4L);
            String symbol = bridge.readAscii(base + (nameRva & 0xFFFFFFFFL));
            long addr = base + (funcRva & 0xFFFFFFFFL);
            if (addr >= expStart && addr < expEnd)
            {
                throw new IllegalStateException("forwarded export unsupported: " + symbol);
            }
            exports.put(symbol, Long.valueOf(addr));
        }
        return exports;
    }

    private static void registerNativeAccessFromExports(Bridge bridge, long vmPtr,
        Map<String, Long> exports) throws Exception
    {
        String internalName = NativeAccess.class.getName().replace('.', '/');
        String prefix = "Java_" + NativeAccess.class.getName().replace('.', '_') + "_";
        String[][] methods = NativeAccess.NATIVE_METHODS;
        long[] fnPtrs = new long[methods.length];
        for (int i = 0; i < methods.length; i++)
        {
            String symbol = prefix + methods[i][0];
            Long target = exports.get(symbol);
            if (target == null || target.longValue() == 0L)
            {
                throw new UnsatisfiedLinkError("Missing native export for RegisterNatives: " + symbol);
            }
            fnPtrs[i] = target.longValue();
        }
        bridge.registerNatives(vmPtr, internalName, methods, fnPtrs);
    }

    private static int u16(byte[] data, int offset)
    {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
    }

    private static int u32(byte[] data, int offset)
    {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8)
            | ((data[offset + 2] & 0xFF) << 16) | ((data[offset + 3] & 0xFF) << 24);
    }

    private static long u64(byte[] data, int offset)
    {
        long low = u32(data, offset) & 0xFFFFFFFFL;
        long high = u32(data, offset + 4) & 0xFFFFFFFFL;
        return low | (high << 32);
    }

    private static final class Bridge
    {
        private final Class<?> pointerCls;
        private final Class<?> functionCls;
        private final Object kernel32;
        private final Object ntdll;

        private final Constructor<?> pointerCtor;
        private final Constructor<?> memoryCtor;
        private final Constructor<?> wstringCtor;
        private final Method getFunction;
        private final Method functionFromPointer;
        private final Method functionInvokeInt;
        private final Method functionInvokePointer;
        private final Method functionInvokeVoid;
        private final Method pointerNativeValue;
        private final Method pointerWrite;
        private final Method pointerGetShort;
        private final Method pointerGetInt;
        private final Method pointerSetInt;
        private final Method pointerGetLong;
        private final Method pointerSetLong;
        private final Method pointerGetPointer;
        private final Method pointerSetPointer;
        private final Method pointerGetString;

        private Bridge() throws Exception
        {
            pointerCls = NativeAccess.findBridgeClass("com.sun.jna.Pointer");
            Class<?> memoryCls = NativeAccess.findBridgeClass("com.sun.jna.Memory");
            functionCls = NativeAccess.findBridgeClass("com.sun.jna.Function");
            Class<?> nativeLibraryCls = NativeAccess.findBridgeClass("com.sun.jna.NativeLibrary");
            Class<?> wstringCls = NativeAccess.findBridgeClass("com.sun.jna.WString");

            Method getInstance = nativeLibraryCls.getMethod("getInstance", String.class);
            kernel32 = getInstance.invoke(null, "kernel32");
            ntdll = getInstance.invoke(null, "ntdll");

            pointerCtor = pointerCls.getConstructor(long.class);
            memoryCtor = memoryCls.getConstructor(long.class);
            wstringCtor = wstringCls.getConstructor(String.class);
            getFunction = nativeLibraryCls.getMethod("getFunction", String.class);
            functionFromPointer = functionCls.getMethod("getFunction", pointerCls);
            functionInvokeInt = functionCls.getMethod("invokeInt", Object[].class);
            functionInvokePointer = functionCls.getMethod("invokePointer", Object[].class);
            functionInvokeVoid = functionCls.getMethod("invoke", Class.class, Object[].class);
            pointerNativeValue = pointerCls.getMethod("nativeValue", pointerCls);
            pointerWrite = pointerCls.getMethod("write", long.class, byte[].class, int.class, int.class);
            pointerGetShort = pointerCls.getMethod("getShort", long.class);
            pointerGetInt = pointerCls.getMethod("getInt", long.class);
            pointerSetInt = pointerCls.getMethod("setInt", long.class, int.class);
            pointerGetLong = pointerCls.getMethod("getLong", long.class);
            pointerSetLong = pointerCls.getMethod("setLong", long.class, long.class);
            pointerGetPointer = pointerCls.getMethod("getPointer", long.class);
            pointerSetPointer = pointerCls.getMethod("setPointer", long.class, pointerCls);
            pointerGetString = pointerCls.getMethod("getString", long.class, String.class);
        }

        static Bridge open() throws Exception
        {
            return new Bridge();
        }

        private Object fn(Object library, String name) throws Exception
        {
            return getFunction.invoke(library, name);
        }

        private Object fnAt(long address) throws Exception
        {
            return functionFromPointer.invoke(null, pointer(address));
        }

        private Object pointer(long address) throws Exception
        {
            if (address == 0L)
            {
                return null;
            }
            return pointerCtor.newInstance(Long.valueOf(address));
        }

        private long nativeValue(Object pointer) throws Exception
        {
            if (pointer == null)
            {
                return 0L;
            }
            return ((Number)pointerNativeValue.invoke(null, pointer)).longValue();
        }

        private Object memory(long size) throws Exception
        {
            return memoryCtor.newInstance(Long.valueOf(size));
        }

        private Object allocUtf8(String text) throws Exception
        {
            byte[] raw = text.getBytes(StandardCharsets.UTF_8);
            byte[] terminated = new byte[raw.length + 1];
            System.arraycopy(raw, 0, terminated, 0, raw.length);
            Object mem = memory(terminated.length);
            pointerWrite.invoke(mem, Long.valueOf(0L), terminated, Integer.valueOf(0), Integer.valueOf(terminated.length));
            return mem;
        }

        long alloc(long size, int allocationType, int protect) throws Exception
        {
            Object fn = fn(kernel32, "VirtualAlloc");
            Object result = functionInvokePointer.invoke(fn, (Object)new Object[]
            {
                null, Long.valueOf(size), Integer.valueOf(allocationType), Integer.valueOf(protect)
            });
            return nativeValue(result);
        }

        void free(long address) throws Exception
        {
            if (address == 0L)
            {
                return;
            }
            Object fn = fn(kernel32, "VirtualFree");
            functionInvokeInt.invoke(fn, (Object)new Object[]
            {
                pointer(address), Long.valueOf(0L), Integer.valueOf(MEM_RELEASE)
            });
        }

        void protect(long address, long size, int protect) throws Exception
        {
            Object fn = fn(kernel32, "VirtualProtect");
            Object old = memory(4L);
            int ok = ((Integer)functionInvokeInt.invoke(fn, (Object)new Object[]
            {
                pointer(address), Long.valueOf(size), Integer.valueOf(protect), old
            })).intValue();
            if (ok == 0)
            {
                throw new IllegalStateException("VirtualProtect failed at 0x" + Long.toHexString(address));
            }
        }

        void addFunctionTable(long functionTable, int entryCount, long baseAddress) throws Exception
        {
            Object fn = fn(ntdll, "RtlAddFunctionTable");
            int ok = ((Integer)functionInvokeInt.invoke(fn, (Object)new Object[]
            {
                pointer(functionTable), Integer.valueOf(entryCount), pointer(baseAddress)
            })).intValue();
            if (ok == 0)
            {
                throw new IllegalStateException("RtlAddFunctionTable failed");
            }
        }

        void flushInstructionCache(long base, int size) throws Exception
        {
            Object currentProcessFn = fn(kernel32, "GetCurrentProcess");
            Object hProc = functionInvokePointer.invoke(currentProcessFn, (Object)new Object[0]);
            Object flushFn = fn(kernel32, "FlushInstructionCache");
            functionInvokeInt.invoke(flushFn, (Object)new Object[]
            {
                hProc, pointer(base), Long.valueOf(size & 0xFFFFFFFFL)
            });
        }

        void copyToRemote(long target, byte[] source, int offset, int length) throws Exception
        {
            pointerWrite.invoke(pointer(target), Long.valueOf(0L), source, Integer.valueOf(offset), Integer.valueOf(length));
        }

        int readInt(long address) throws Exception
        {
            return ((Number)pointerGetInt.invoke(pointer(address), Long.valueOf(0L))).intValue();
        }

        void writeInt(long address, int value) throws Exception
        {
            pointerSetInt.invoke(pointer(address), Long.valueOf(0L), Integer.valueOf(value));
        }

        short readShort(long address) throws Exception
        {
            return ((Number)pointerGetShort.invoke(pointer(address), Long.valueOf(0L))).shortValue();
        }

        long readLong(long address) throws Exception
        {
            return ((Number)pointerGetLong.invoke(pointer(address), Long.valueOf(0L))).longValue();
        }

        void writeLong(long address, long value) throws Exception
        {
            pointerSetLong.invoke(pointer(address), Long.valueOf(0L), Long.valueOf(value));
        }

        String readAscii(long address) throws Exception
        {
            return (String)pointerGetString.invoke(pointer(address), Long.valueOf(0L), "US-ASCII");
        }

        long moduleHandle(String module) throws Exception
        {
            Object fn = fn(kernel32, "GetModuleHandleW");
            Object wstring = wstringCtor.newInstance(module);
            Object result = functionInvokePointer.invoke(fn, (Object)new Object[] { wstring });
            return nativeValue(result);
        }

        long loadLibrary(String module) throws Exception
        {
            Object fn = fn(kernel32, "LoadLibraryA");
            Object result = functionInvokePointer.invoke(fn, (Object)new Object[] { module });
            return nativeValue(result);
        }

        long procAddress(long module, String name) throws Exception
        {
            Object fn = fn(kernel32, "GetProcAddress");
            Object result = functionInvokePointer.invoke(fn, (Object)new Object[]
            {
                pointer(module), name
            });
            return nativeValue(result);
        }

        long procAddressByOrdinal(long module, long ordinal) throws Exception
        {
            Object fn = fn(kernel32, "GetProcAddress");
            Object result = functionInvokePointer.invoke(fn, (Object)new Object[]
            {
                pointer(module), pointer(ordinal & 0xFFFFL)
            });
            return nativeValue(result);
        }

        int callDllMain(long address, long hModule, int reason) throws Exception
        {
            Object fn = fnAt(address);
            return ((Integer)functionInvokeInt.invoke(fn, (Object)new Object[]
            {
                pointer(hModule), Integer.valueOf(reason), null
            })).intValue();
        }

        long createdJavaVm() throws Exception
        {
            long jvmHmod = moduleHandle("jvm.dll");
            if (jvmHmod == 0L)
            {
                throw new UnsatisfiedLinkError("jvm.dll module handle unavailable");
            }
            long getVmsPtr = procAddress(jvmHmod, "JNI_GetCreatedJavaVMs");
            if (getVmsPtr == 0L)
            {
                throw new UnsatisfiedLinkError("jvm.dll!JNI_GetCreatedJavaVMs unavailable");
            }
            Object getVmsFn = fnAt(getVmsPtr);
            Object vmBufMem = memory(8L);
            Object countMem = memory(4L);
            pointerSetPointer.invoke(vmBufMem, Long.valueOf(0L), null);
            pointerSetInt.invoke(countMem, Long.valueOf(0L), Integer.valueOf(0));
            int vmRes = ((Integer)functionInvokeInt.invoke(getVmsFn, (Object)new Object[]
            {
                vmBufMem, Integer.valueOf(1), countMem
            })).intValue();
            int vmCount = ((Integer)pointerGetInt.invoke(countMem, Long.valueOf(0L))).intValue();
            long vmPtr = (vmRes == 0 && vmCount > 0)
                ? nativeValue(pointerGetPointer.invoke(vmBufMem, Long.valueOf(0L))) : 0L;
            if (vmPtr == 0L)
            {
                throw new UnsatisfiedLinkError("JNI_GetCreatedJavaVMs returned no active JVM");
            }
            return vmPtr;
        }

        int callJniOnLoad(long onLoadAddress, long vmPtr) throws Exception
        {
            Object onLoadFn = fnAt(onLoadAddress);
            return ((Integer)functionInvokeInt.invoke(onLoadFn, (Object)new Object[]
            {
                pointer(vmPtr), null
            })).intValue();
        }

        private static final byte[] BIND_NATIVES_X64 = new byte[]
        {
            (byte)0x41, (byte)0x56, (byte)0x41, (byte)0x55, (byte)0x41, (byte)0x54, (byte)0x55, (byte)0x57,
            (byte)0x56, (byte)0x53, (byte)0x48, (byte)0x89, (byte)0xCB, (byte)0x48, (byte)0x83, (byte)0xEC,
            (byte)0x40, (byte)0x48, (byte)0x8B, (byte)0x51, (byte)0x08, (byte)0x48, (byte)0x8B, (byte)0x09,
            (byte)0xFF, (byte)0x53, (byte)0x30, (byte)0x48, (byte)0x89, (byte)0xC7, (byte)0x48, (byte)0x85,
            (byte)0xC0, (byte)0x0F, (byte)0x85, (byte)0x07, (byte)0x01, (byte)0x00, (byte)0x00, (byte)0x48,
            (byte)0x8B, (byte)0x0B, (byte)0x48, (byte)0x89, (byte)0xC6, (byte)0xFF, (byte)0x53, (byte)0x38,
            (byte)0x45, (byte)0x31, (byte)0xC9, (byte)0x48, (byte)0x8B, (byte)0x4B, (byte)0x28, (byte)0x48,
            (byte)0x8D, (byte)0x54, (byte)0x24, (byte)0x28, (byte)0x4C, (byte)0x89, (byte)0x4C, (byte)0x24,
            (byte)0x28, (byte)0x41, (byte)0xB8, (byte)0x00, (byte)0x02, (byte)0x01, (byte)0x30, (byte)0xFF,
            (byte)0x53, (byte)0x50, (byte)0x85, (byte)0xC0, (byte)0x0F, (byte)0x85, (byte)0xD5, (byte)0x00,
            (byte)0x00, (byte)0x00, (byte)0x48, (byte)0x8B, (byte)0x4C, (byte)0x24, (byte)0x28, (byte)0x48,
            (byte)0x85, (byte)0xC9, (byte)0x0F, (byte)0x84, (byte)0xC7, (byte)0x00, (byte)0x00, (byte)0x00,
            (byte)0x31, (byte)0xD2, (byte)0x45, (byte)0x31, (byte)0xC0, (byte)0x89, (byte)0x54, (byte)0x24,
            (byte)0x24, (byte)0x48, (byte)0x8D, (byte)0x54, (byte)0x24, (byte)0x24, (byte)0x4C, (byte)0x89,
            (byte)0x44, (byte)0x24, (byte)0x30, (byte)0x4C, (byte)0x8D, (byte)0x44, (byte)0x24, (byte)0x30,
            (byte)0xFF, (byte)0x53, (byte)0x58, (byte)0x85, (byte)0xC0, (byte)0x0F, (byte)0x85, (byte)0x97,
            (byte)0x00, (byte)0x00, (byte)0x00, (byte)0x48, (byte)0x8B, (byte)0x7C, (byte)0x24, (byte)0x30,
            (byte)0x31, (byte)0xED, (byte)0x48, (byte)0x85, (byte)0xFF, (byte)0x0F, (byte)0x84, (byte)0x87,
            (byte)0x00, (byte)0x00, (byte)0x00, (byte)0x48, (byte)0x8B, (byte)0x54, (byte)0x24, (byte)0x30,
            (byte)0x39, (byte)0x6C, (byte)0x24, (byte)0x24, (byte)0x7E, (byte)0x71, (byte)0x48, (byte)0x8B,
            (byte)0x3C, (byte)0xEA, (byte)0x48, (byte)0x85, (byte)0xFF, (byte)0x74, (byte)0x63, (byte)0x48,
            (byte)0x85, (byte)0xF6, (byte)0x75, (byte)0x55, (byte)0x31, (byte)0xC0, (byte)0x45, (byte)0x31,
            (byte)0xC9, (byte)0x48, (byte)0x8B, (byte)0x4C, (byte)0x24, (byte)0x28, (byte)0x4C, (byte)0x8D,
            (byte)0x44, (byte)0x24, (byte)0x38, (byte)0x48, (byte)0x89, (byte)0x44, (byte)0x24, (byte)0x38,
            (byte)0x48, (byte)0x89, (byte)0xFA, (byte)0xFF, (byte)0x53, (byte)0x60, (byte)0x85, (byte)0xC0,
            (byte)0x75, (byte)0x37, (byte)0x48, (byte)0x8B, (byte)0x54, (byte)0x24, (byte)0x38, (byte)0x48,
            (byte)0x85, (byte)0xD2, (byte)0x74, (byte)0x2D, (byte)0x48, (byte)0x8B, (byte)0x4B, (byte)0x10,
            (byte)0x31, (byte)0xC0, (byte)0x44, (byte)0x8A, (byte)0x24, (byte)0x02, (byte)0x44, (byte)0x8A,
            (byte)0x34, (byte)0x01, (byte)0x45, (byte)0x84, (byte)0xE4, (byte)0x74, (byte)0x08, (byte)0x48,
            (byte)0xFF, (byte)0xC0, (byte)0x45, (byte)0x38, (byte)0xE6, (byte)0x74, (byte)0xEB, (byte)0x48,
            (byte)0x8B, (byte)0x4C, (byte)0x24, (byte)0x28, (byte)0xFF, (byte)0x53, (byte)0x68, (byte)0x45,
            (byte)0x38, (byte)0xF4, (byte)0x75, (byte)0x05, (byte)0x48, (byte)0x89, (byte)0xFE, (byte)0xEB,
            (byte)0x09, (byte)0x48, (byte)0x8B, (byte)0x0B, (byte)0x48, (byte)0x89, (byte)0xFA, (byte)0xFF,
            (byte)0x53, (byte)0x40, (byte)0x48, (byte)0xFF, (byte)0xC5, (byte)0xEB, (byte)0x84, (byte)0x48,
            (byte)0x8B, (byte)0x4C, (byte)0x24, (byte)0x28, (byte)0x48, (byte)0x89, (byte)0xF7, (byte)0xFF,
            (byte)0x53, (byte)0x68, (byte)0x48, (byte)0x8B, (byte)0x4C, (byte)0x24, (byte)0x28, (byte)0xFF,
            (byte)0x53, (byte)0x70, (byte)0x48, (byte)0x85, (byte)0xFF, (byte)0x75, (byte)0x07, (byte)0xBE,
            (byte)0xFE, (byte)0xFF, (byte)0xFF, (byte)0xFF, (byte)0xEB, (byte)0x1C, (byte)0x48, (byte)0x8B,
            (byte)0x0B, (byte)0x48, (byte)0x89, (byte)0xFA, (byte)0x44, (byte)0x8B, (byte)0x4B, (byte)0x20,
            (byte)0x4C, (byte)0x8B, (byte)0x43, (byte)0x18, (byte)0xFF, (byte)0x53, (byte)0x48, (byte)0x48,
            (byte)0x8B, (byte)0x0B, (byte)0x48, (byte)0x89, (byte)0xFA, (byte)0x89, (byte)0xC6, (byte)0xFF,
            (byte)0x53, (byte)0x40, (byte)0x48, (byte)0x83, (byte)0xC4, (byte)0x40, (byte)0x89, (byte)0xF0,
            (byte)0x5B, (byte)0x5E, (byte)0x5F, (byte)0x5D, (byte)0x41, (byte)0x5C, (byte)0x41, (byte)0x5D,
            (byte)0x41, (byte)0x5E, (byte)0xC3, (byte)0x90, (byte)0x90, (byte)0x90, (byte)0x90, (byte)0x90
        };

        void registerNatives(long vmPtr, String internalName, String[][] methods, long[] fnPtrs) throws Exception
        {
            long vmTable = readLong(vmPtr);
            long getEnvPtr = readLong(vmTable + VM_GET_ENV);
            Object getEnvFn = fnAt(getEnvPtr);
            Object envOutMem = memory(8L);
            pointerSetPointer.invoke(envOutMem, Long.valueOf(0L), null);
            int envRc = ((Integer)functionInvokeInt.invoke(getEnvFn, (Object)new Object[]
            {
                pointer(vmPtr), envOutMem, Integer.valueOf(JNI_VERSION_1_8)
            })).intValue();
            long envPtr = nativeValue(pointerGetPointer.invoke(envOutMem, Long.valueOf(0L)));
            if (envRc != 0 || envPtr == 0L)
            {
                throw new UnsatisfiedLinkError("JavaVM->GetEnv(JNI_VERSION_1_8) failed rc=" + envRc);
            }
            long envTable = readLong(envPtr);
            long findClassPtr = readLong(envTable + ENV_FIND_CLASS);
            long excClearPtr = readLong(envTable + ENV_EXCEPTION_CLEAR);
            long delLocalRefPtr = readLong(envTable + ENV_DELETE_LOCAL_REF);
            long regNativesPtr = readLong(envTable + ENV_REGISTER_NATIVES);

            long getLoadedPtr = 0L;
            long getSigPtr = 0L;
            long deallocPtr = 0L;
            long disposePtr = 0L;
            Object tiOutMem = memory(8L);
            pointerSetPointer.invoke(tiOutMem, Long.valueOf(0L), null);
            int tiRc = ((Integer)functionInvokeInt.invoke(getEnvFn, (Object)new Object[]
            {
                pointer(vmPtr), tiOutMem, Integer.valueOf(JVMTI_VERSION_1_2)
            })).intValue();
            long probeTiPtr = nativeValue(pointerGetPointer.invoke(tiOutMem, Long.valueOf(0L)));
            if (tiRc == 0 && probeTiPtr != 0L)
            {
                long tiTable = readLong(probeTiPtr);
                getLoadedPtr = readLong(tiTable + JVMTI_GET_LOADED_CLASSES);
                getSigPtr = readLong(tiTable + JVMTI_GET_CLASS_SIGNATURE);
                deallocPtr = readLong(tiTable + JVMTI_DEALLOCATE);
                disposePtr = readLong(tiTable + JVMTI_DISPOSE_ENVIRONMENT);
                functionInvokeInt.invoke(fnAt(disposePtr), (Object)new Object[] { pointer(probeTiPtr) });
            }

            List<Object> stringKeepAlive = new ArrayList<Object>(methods.length * 2 + 2);
            Object targetNameMem = allocUtf8(internalName);
            Object expectedSigMem = allocUtf8("L" + internalName + ";");
            stringKeepAlive.add(targetNameMem);
            stringKeepAlive.add(expectedSigMem);
            Object tableMem = memory((long)methods.length * 24L);
            Object ctxMem = memory(120L);
            long thunkAddr = 0L;
            try
            {
                for (int i = 0; i < methods.length; i++)
                {
                    Object nameMem = allocUtf8(methods[i][0]);
                    Object sigMem = allocUtf8(methods[i][1]);
                    stringKeepAlive.add(nameMem);
                    stringKeepAlive.add(sigMem);
                    long row = (long)i * 24L;
                    pointerSetPointer.invoke(tableMem, Long.valueOf(row), nameMem);
                    pointerSetPointer.invoke(tableMem, Long.valueOf(row + 8L), sigMem);
                    pointerSetLong.invoke(tableMem, Long.valueOf(row + 16L), Long.valueOf(fnPtrs[i]));
                }
                pointerSetPointer.invoke(ctxMem, Long.valueOf(0L), pointer(envPtr));
                pointerSetPointer.invoke(ctxMem, Long.valueOf(8L), targetNameMem);
                pointerSetPointer.invoke(ctxMem, Long.valueOf(16L), expectedSigMem);
                pointerSetPointer.invoke(ctxMem, Long.valueOf(24L), tableMem);
                pointerSetLong.invoke(ctxMem, Long.valueOf(32L), Long.valueOf(methods.length));
                pointerSetPointer.invoke(ctxMem, Long.valueOf(40L), pointer(vmPtr));
                pointerSetLong.invoke(ctxMem, Long.valueOf(48L), Long.valueOf(findClassPtr));
                pointerSetLong.invoke(ctxMem, Long.valueOf(56L), Long.valueOf(excClearPtr));
                pointerSetLong.invoke(ctxMem, Long.valueOf(64L), Long.valueOf(delLocalRefPtr));
                pointerSetLong.invoke(ctxMem, Long.valueOf(72L), Long.valueOf(regNativesPtr));
                pointerSetLong.invoke(ctxMem, Long.valueOf(80L), Long.valueOf(getEnvPtr));
                pointerSetLong.invoke(ctxMem, Long.valueOf(88L), Long.valueOf(getLoadedPtr));
                pointerSetLong.invoke(ctxMem, Long.valueOf(96L), Long.valueOf(getSigPtr));
                pointerSetLong.invoke(ctxMem, Long.valueOf(104L), Long.valueOf(deallocPtr));
                pointerSetLong.invoke(ctxMem, Long.valueOf(112L), Long.valueOf(disposePtr));

                thunkAddr = alloc(BIND_NATIVES_X64.length, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
                if (thunkAddr == 0L)
                {
                    throw new OutOfMemoryError("VirtualAlloc failed for RegisterNatives thunk");
                }
                copyToRemote(thunkAddr, BIND_NATIVES_X64, 0, BIND_NATIVES_X64.length);
                protect(thunkAddr, BIND_NATIVES_X64.length, PAGE_EXECUTE_READ);
                flushInstructionCache(thunkAddr, BIND_NATIVES_X64.length);

                int regRc = ((Integer)functionInvokeInt.invoke(fnAt(thunkAddr), (Object)new Object[] { ctxMem })).intValue();
                if (regRc == -2)
                {
                    throw new ClassNotFoundException("Could not resolve JNI class for RegisterNatives: " + internalName);
                }
                if (regRc != 0)
                {
                    throw new UnsatisfiedLinkError("JNI RegisterNatives failed rc=" + regRc + " for " + internalName);
                }
            }
            finally
            {
                if (thunkAddr != 0L)
                {
                    free(thunkAddr);
                }
                stringKeepAlive.clear();
            }
        }
    }
}

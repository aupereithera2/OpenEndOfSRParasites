package transcen.nativeagent;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;

public final class RebootKiller implements ClassFileTransformer
{
    private static final byte ACONST_NULL = 0x01;
    private static final byte NOP = 0x00;
    private static final byte POP = 0x57;
    private static final byte POP2 = 0x58;

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> beingRedefined,
            ProtectionDomain protectionDomain, byte[] bytes)
    {
        if (bytes == null || bytes.length < 32)
        {
            return null;
        }
        if (!contains(bytes, "java/lang/System") && !contains(bytes, "java/lang/Runtime")
                && !contains(bytes, "com/sun/tools/attach"))
        {
            return null;
        }
        try
        {
            int count = u2(bytes, 8);
            int[] offset = new int[count];
            int[] tag = new int[count];
            int cursor = 10;
            for (int i = 1; i < count; i++)
            {
                int kind = bytes[cursor++] & 0xFF;
                tag[i] = kind;
                offset[i] = cursor;
                switch (kind)
                {
                    case 1:
                        int length = u2(bytes, cursor);
                        cursor += 2 + length;
                        break;
                    case 3:
                    case 4:
                        cursor += 4;
                        break;
                    case 5:
                    case 6:
                        cursor += 8;
                        i++;
                        break;
                    case 7:
                    case 8:
                    case 16:
                    case 19:
                    case 20:
                        cursor += 2;
                        break;
                    case 9:
                    case 10:
                    case 11:
                    case 12:
                    case 17:
                    case 18:
                        cursor += 4;
                        break;
                    case 15:
                        cursor += 3;
                        break;
                    default:
                        return null;
                }
                if (cursor > bytes.length)
                {
                    return null;
                }
            }

            int interfaces = u2(bytes, cursor + 6);
            int p = cursor + 8 + 2 * interfaces;
            int fields = u2(bytes, p);
            p += 2;
            p = skipMembers(bytes, p, fields);
            int methods = u2(bytes, p);
            p += 2;
            boolean changed = false;
            for (int m = 0; m < methods; m++)
            {
                int methodName = u2(bytes, p + 2);
                int methodDesc = u2(bytes, p + 4);
                p += 6;
                int attributes = u2(bytes, p);
                p += 2;
                for (int a = 0; a < attributes; a++)
                {
                    int nameIndex = u2(bytes, p);
                    long length = u4(bytes, p + 2);
                    int body = p + 6;
                    if ("Code".equals(utf8(bytes, tag, offset, nameIndex)))
                    {
                        int codeLength = (int) u4(bytes, body + 4);
                        int code = body + 8;
                        if (code >= 0 && codeLength >= 0 && code + codeLength <= bytes.length)
                        {
                            String declaredName = utf8(bytes, tag, offset, methodName);
                            String declaredDesc = utf8(bytes, tag, offset, methodDesc);
                            if ("java/lang/Shutdown".equals(className)
                                    && ("exit".equals(declaredName) || "halt".equals(declaredName))
                                    && "(I)V".equals(declaredDesc))
                            {
                                for (int i = 0; i < codeLength; i++)
                                {
                                    bytes[code + i] = i == 0 ? (byte) 0xB1 : NOP;
                                }
                                changed = true;
                            }
                            else
                            {
                                changed |= scanCode(bytes, code, codeLength, count, tag, offset);
                            }
                        }
                    }
                    p = body + (int) length;
                }
            }
            return changed ? bytes : null;
        }
        catch (Throwable ignored)
        {
            return null;
        }
    }

    private static boolean scanCode(byte[] bytes, int start, int length, int count,
            int[] tag, int[] offset)
    {
        boolean changed = false;
        int end = start + length;
        for (int pos = start; pos + 2 < end; pos++)
        {
            int opcode = bytes[pos] & 0xFF;
            if (opcode != 0xB8 && opcode != 0xB6)
            {
                continue;
            }
            int ref = u2(bytes, pos + 1);
            if (ref <= 0 || ref >= count || tag[ref] != 10)
            {
                continue;
            }
            int classIndex = u2(bytes, offset[ref]);
            int nameType = u2(bytes, offset[ref] + 2);
            if (classIndex <= 0 || classIndex >= count || tag[classIndex] != 7
                    || nameType <= 0 || nameType >= count || tag[nameType] != 12)
            {
                continue;
            }
            String owner = utf8(bytes, tag, offset, u2(bytes, offset[classIndex]));
            String name = utf8(bytes, tag, offset, u2(bytes, offset[nameType]));
            String desc = utf8(bytes, tag, offset, u2(bytes, offset[nameType] + 2));
            if ("java/lang/System".equals(owner) && "exit".equals(name)
                    && "(I)V".equals(desc) && opcode == 0xB8)
            {
                bytes[pos] = POP;
                bytes[pos + 1] = NOP;
                bytes[pos + 2] = NOP;
                changed = true;
            }
            else if ("java/lang/Runtime".equals(owner)
                    && ("halt".equals(name) || "exit".equals(name))
                    && "(I)V".equals(desc) && opcode == 0xB6)
            {
                bytes[pos] = POP2;
                bytes[pos + 1] = NOP;
                bytes[pos + 2] = NOP;
                changed = true;
            }
            else if (isAttachOwner(owner) && "attach".equals(name) && opcode == 0xB8)
            {
                bytes[pos] = ACONST_NULL;
                bytes[pos + 1] = NOP;
                bytes[pos + 2] = NOP;
                changed = true;
            }
            else if (isAttachOwner(owner) && isAgentLoader(name) && opcode == 0xB6)
            {
                int pops = 1 + argumentCount(desc);
                if (pops >= 1 && pops <= 3)
                {
                    bytes[pos] = POP;
                    bytes[pos + 1] = pops >= 2 ? POP : NOP;
                    bytes[pos + 2] = pops >= 3 ? POP : NOP;
                    changed = true;
                }
            }
        }
        return changed;
    }

    private static int skipMembers(byte[] bytes, int p, int count)
    {
        for (int i = 0; i < count; i++)
        {
            p += 6;
            int attributes = u2(bytes, p);
            p += 2;
            for (int a = 0; a < attributes; a++)
            {
                long length = u4(bytes, p + 2);
                p += 6 + (int) length;
            }
        }
        return p;
    }

    private static boolean isAttachOwner(String owner)
    {
        return "com/sun/tools/attach/VirtualMachine".equals(owner)
                || "sun/tools/attach/HotSpotVirtualMachine".equals(owner);
    }

    private static boolean isAgentLoader(String name)
    {
        return "loadAgent".equals(name) || "loadAgentLibrary".equals(name)
                || "loadAgentPath".equals(name);
    }

    private static int argumentCount(String desc)
    {
        int count = 0;
        int i = desc.indexOf('(') + 1;
        while (i > 0 && i < desc.length() && desc.charAt(i) != ')')
        {
            char c = desc.charAt(i);
            if (c == '[')
            {
                i++;
                continue;
            }
            if (c == 'L')
            {
                int end = desc.indexOf(';', i);
                if (end < 0)
                {
                    return count;
                }
                i = end + 1;
                count++;
                continue;
            }
            i++;
            count++;
        }
        return count;
    }

    private static String utf8(byte[] bytes, int[] tag, int[] offset, int index)
    {
        if (index <= 0 || index >= tag.length || tag[index] != 1)
        {
            return null;
        }
        int cursor = offset[index];
        int length = u2(bytes, cursor);
        return new String(bytes, cursor + 2, length, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static int u2(byte[] bytes, int offset)
    {
        if (offset < 0 || offset + 1 >= bytes.length)
        {
            throw new IndexOutOfBoundsException();
        }
        return ((bytes[offset] & 0xFF) << 8) | (bytes[offset + 1] & 0xFF);
    }

    private static long u4(byte[] bytes, int offset)
    {
        if (offset < 0 || offset + 3 >= bytes.length)
        {
            throw new IndexOutOfBoundsException();
        }
        return ((long) (bytes[offset] & 0xFF) << 24)
                | ((bytes[offset + 1] & 0xFF) << 16)
                | ((bytes[offset + 2] & 0xFF) << 8)
                | (bytes[offset + 3] & 0xFF);
    }

    private static boolean contains(byte[] bytes, String text)
    {
        byte[] needle = text.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        outer:
        for (int i = 0; i <= bytes.length - needle.length; i++)
        {
            for (int j = 0; j < needle.length; j++)
            {
                if (bytes[i + j] != needle[j])
                {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }
}

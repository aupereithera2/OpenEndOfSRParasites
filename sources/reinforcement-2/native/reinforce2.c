#include <windows.h>
#include <winternl.h>
#include <bcrypt.h>
#include <stdio.h>
#include <string.h>
#include <wchar.h>
#include <stdint.h>
#include <aclapi.h>
#include <sddl.h>
#include "MinHook.h"
#include "reinforce2.h"
#include "reinforce2-allowlist.h"
#include "own_patch_authority.h"

#define SHA256_SIZE 32
#define DLL_ACCESS_DENIED ((NTSTATUS)0xc0000022L)

typedef NTSTATUS (NTAPI *load_dll_fn)(PWSTR, PULONG, PUNICODE_STRING, PVOID *);
typedef NTSTATUS (NTAPI *create_section_fn)(PHANDLE, ACCESS_MASK, POBJECT_ATTRIBUTES,
        PLARGE_INTEGER, ULONG, ULONG, HANDLE);
static load_dll_fn original_load_dll;
static create_section_fn original_create_section;
static jvmtiError (JNICALL *original_relinquish)(jvmtiEnv *, const jvmtiCapabilities *);
static int (*is_owned)(jvmtiEnv *);
static unsigned char self_digest[SHA256_SIZE];
static int self_digest_ready;
static BCRYPT_ALG_HANDLE sha256;
static int (*authorize_java_origin)(void);
static int hash_file(HANDLE file,unsigned char result[SHA256_SIZE]);
static DWORD denied_load_tls = TLS_OUT_OF_INDEXES;

void reinforce2_reset_denied_load(void) {
    if (denied_load_tls != TLS_OUT_OF_INDEXES) TlsSetValue(denied_load_tls, NULL);
}

int reinforce2_consume_denied_load(void) {
    if (denied_load_tls == TLS_OUT_OF_INDEXES) return 0;
    int denied = TlsGetValue(denied_load_tls) != NULL;
    TlsSetValue(denied_load_tls, NULL);
    return denied;
}

static void note_denied_load(void) {
    if (denied_load_tls != TLS_OUT_OF_INDEXES) TlsSetValue(denied_load_tls, (void *)1);
}

typedef DWORD (WINAPI *window_thread_fn)(HWND, LPDWORD);
typedef HWND (WINAPI *create_window_w_fn)(DWORD,LPCWSTR,LPCWSTR,DWORD,int,int,int,int,HWND,HMENU,HINSTANCE,LPVOID);
typedef HWND (WINAPI *create_window_a_fn)(DWORD,LPCSTR,LPCSTR,DWORD,int,int,int,int,HWND,HMENU,HINSTANCE,LPVOID);
typedef HWND (WINAPI *set_parent_fn)(HWND,HWND);
typedef LONG_PTR (WINAPI *window_long_fn)(HWND,int,LONG_PTR);
static window_thread_fn window_thread;
static create_window_w_fn original_create_window_w;
static create_window_a_fn original_create_window_a;
static set_parent_fn original_set_parent;
static window_long_fn original_window_long_w, original_window_long_a;
static void *window_hook_targets[5];
static volatile LONG window_blocks;

static DWORD own_window_thread(HWND window) {
    DWORD process=0;
    DWORD thread=window ? window_thread(window,&process) : 0;
    return process==GetCurrentProcessId() ? thread : 0;
}
static int cross_thread_parent(HWND parent) {
    DWORD thread=own_window_thread(parent);
    return thread && thread!=GetCurrentThreadId();
}
static int cross_thread_pair(HWND child,HWND parent) {
    DWORD a=own_window_thread(child), b=own_window_thread(parent);
    return a && b && a!=b;
}
static void deny_window_link(const char *entry) {
    if(InterlockedIncrement(&window_blocks)<=12) {
        fprintf(stderr,"[reinforce2] Cross-thread native window attachment denied entry=%s callerTid=%lu\n",entry,GetCurrentThreadId());
        fflush(stderr);
    }
    SetLastError(ERROR_ACCESS_DENIED);
}
static HWND WINAPI guard_create_window_w(DWORD ex,LPCWSTR cls,LPCWSTR title,DWORD style,
        int x,int y,int width,int height,HWND parent,HMENU menu,HINSTANCE instance,LPVOID data) {
    if(cross_thread_parent(parent)){deny_window_link("CreateWindowExW");return NULL;}
    return original_create_window_w(ex,cls,title,style,x,y,width,height,parent,menu,instance,data);
}
static HWND WINAPI guard_create_window_a(DWORD ex,LPCSTR cls,LPCSTR title,DWORD style,
        int x,int y,int width,int height,HWND parent,HMENU menu,HINSTANCE instance,LPVOID data) {
    if(cross_thread_parent(parent)){deny_window_link("CreateWindowExA");return NULL;}
    return original_create_window_a(ex,cls,title,style,x,y,width,height,parent,menu,instance,data);
}
static HWND WINAPI guard_set_parent(HWND child,HWND parent) {
    if(cross_thread_pair(child,parent)){deny_window_link("SetParent");return NULL;}
    return original_set_parent(child,parent);
}
static int deny_window_long(HWND window,int index,LONG_PTR value) {
    if(index==GWLP_HWNDPARENT && cross_thread_pair(window,(HWND)value))return 1;
    return index==GWLP_WNDPROC && cross_thread_parent(window);
}
static LONG_PTR WINAPI guard_window_long_w(HWND window,int index,LONG_PTR value) {
    if(deny_window_long(window,index,value)){deny_window_link("SetWindowLongPtrW");return 0;}
    return original_window_long_w(window,index,value);
}
static LONG_PTR WINAPI guard_window_long_a(HWND window,int index,LONG_PTR value) {
    if(deny_window_long(window,index,value)){deny_window_link("SetWindowLongPtrA");return 0;}
    return original_window_long_a(window,index,value);
}
static void remove_window_guards(void) {
    for(size_t i=0;i<ARRAYSIZE(window_hook_targets);i++)
        if(window_hook_targets[i]){MH_RemoveHook(window_hook_targets[i]);window_hook_targets[i]=NULL;}
}
static MH_STATUS install_window_guards(void) {
    HMODULE user=GetModuleHandleW(L"user32.dll");
    if(!user)user=LoadLibraryExW(L"user32.dll",NULL,LOAD_LIBRARY_SEARCH_SYSTEM32);
    if(!user)return MH_ERROR_MODULE_NOT_FOUND;
    window_thread=(window_thread_fn)GetProcAddress(user,"GetWindowThreadProcessId");
    if(!window_thread)return MH_ERROR_FUNCTION_NOT_FOUND;
    const char *names[]={"CreateWindowExW","CreateWindowExA","SetParent","SetWindowLongPtrW","SetWindowLongPtrA"};
    void *guards[]={(void *)guard_create_window_w,(void *)guard_create_window_a,(void *)guard_set_parent,(void *)guard_window_long_w,(void *)guard_window_long_a};
    void **originals[]={(void **)&original_create_window_w,(void **)&original_create_window_a,(void **)&original_set_parent,(void **)&original_window_long_w,(void **)&original_window_long_a};
    MH_STATUS status=MH_OK;
    for(size_t i=0;i<ARRAYSIZE(names);i++) {
        void *target=(void *)GetProcAddress(user,names[i]);
        if(!target){status=MH_ERROR_FUNCTION_NOT_FOUND;break;}
        status=MH_CreateHook(target,guards[i],originals[i]);
        if(status!=MH_OK)break;
        window_hook_targets[i]=target;
    }
    for(size_t i=0;status==MH_OK && i<ARRAYSIZE(names);i++)status=MH_EnableHook(window_hook_targets[i]);
    if(status!=MH_OK)remove_window_guards();
    else fprintf(stderr,"[reinforce2] Native window input-queue integrity ready\n");
    return status;
}

typedef BOOL (WINAPI *protect_fn)(LPVOID,SIZE_T,DWORD,PDWORD);
typedef BOOL (WINAPI *protect_ex_fn)(HANDLE,LPVOID,SIZE_T,DWORD,PDWORD);
typedef NTSTATUS (NTAPI *nt_protect_fn)(HANDLE,PVOID *,PSIZE_T,ULONG,PULONG);
typedef NTSTATUS (NTAPI *nt_write_fn)(HANDLE,PVOID,const VOID *,SIZE_T,PSIZE_T);
static protect_fn original_protect;
static protect_ex_fn original_protect_ex;
static nt_protect_fn original_nt_protect;
static nt_write_fn original_nt_write;
static void *page_hook_targets[4];
static HMODULE code_owner,code_ntdll,code_kernel,code_base,code_jvm;
static SRWLOCK own_patch_lock=SRWLOCK_INIT;
static HMODULE own_patch_images[8];
static size_t own_patch_count;
static volatile LONG own_patch_permits;
static volatile LONG code_blocks;

static int overlap_range(uintptr_t a,SIZE_T n,uintptr_t b,SIZE_T m) {
    return n && m && (a>=b ? a-b<m : b-a<n);
}
static int immutable_image_region(const MEMORY_BASIC_INFORMATION *region,uintptr_t address,SIZE_T length) {
    if(region->Type!=MEM_IMAGE||region->State!=MEM_COMMIT)return 0;
    DWORD protection=region->Protect&0xff;
    if(protection==PAGE_READONLY || protection==PAGE_EXECUTE || protection==PAGE_EXECUTE_READ
            ||protection==PAGE_EXECUTE_READWRITE||protection==PAGE_EXECUTE_WRITECOPY)return 1;
    unsigned char *base=(unsigned char *)region->AllocationBase;
    MEMORY_BASIC_INFORMATION header;
    if(!VirtualQuery(base,&header,sizeof(header))||header.State!=MEM_COMMIT
            ||(header.Protect&(PAGE_NOACCESS|PAGE_GUARD)))return 0;
    IMAGE_DOS_HEADER *dos=(IMAGE_DOS_HEADER *)base;
    if(dos->e_magic!=IMAGE_DOS_SIGNATURE||dos->e_lfanew<0||dos->e_lfanew>0x100000)return 0;
    IMAGE_NT_HEADERS64 *pe=(IMAGE_NT_HEADERS64 *)(base+dos->e_lfanew);
    MEMORY_BASIC_INFORMATION nt;
    if(!VirtualQuery(pe,&nt,sizeof(nt))||nt.State!=MEM_COMMIT||(nt.Protect&(PAGE_NOACCESS|PAGE_GUARD)))return 0;
    if(pe->Signature!=IMAGE_NT_SIGNATURE||pe->OptionalHeader.Magic!=IMAGE_NT_OPTIONAL_HDR64_MAGIC)return 0;
    IMAGE_DATA_DIRECTORY iat=pe->OptionalHeader.DataDirectory[IMAGE_DIRECTORY_ENTRY_IAT];
    return iat.VirtualAddress && overlap_range(address,length,(uintptr_t)base+iat.VirtualAddress,iat.Size);
}
static int patch_caller_allowed(void *caller,void *target_base) {
    MEMORY_BASIC_INFORMATION origin;
    if(!VirtualQuery(caller,&origin,sizeof(origin))||origin.Type!=MEM_IMAGE)return 0;
    void *module=origin.AllocationBase;
    return module==code_owner||module==code_ntdll||module==code_kernel||module==code_base||module==code_jvm||module==target_base;
}
static int own_patch_image(void *caller){
    HMODULE module=NULL;
    if(!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS,(LPCWSTR)caller,&module))return 0;
    int trusted=0;AcquireSRWLockShared(&own_patch_lock);
    for(size_t i=0;i<own_patch_count;i++)if(own_patch_images[i]==module){trusted=1;break;}
    ReleaseSRWLockShared(&own_patch_lock);
    if(trusted){FreeLibrary(module);return 1;}
    WCHAR *path=(WCHAR *)HeapAlloc(GetProcessHeap(),0,32768*sizeof(WCHAR));
    HANDLE file=INVALID_HANDLE_VALUE;
    if(path){
        DWORD n=GetModuleFileNameW(module,path,32768);
        if(n&&n<32768)file=CreateFileW(path,GENERIC_READ,FILE_SHARE_READ,NULL,OPEN_EXISTING,FILE_ATTRIBUTE_NORMAL,NULL);
        HeapFree(GetProcessHeap(),0,path);
    }
    unsigned char digest[SHA256_SIZE];
    if(file!=INVALID_HANDLE_VALUE){if(hash_file(file,digest))for(size_t i=0;i<ARRAYSIZE(own_patch_digests);i++)if(!memcmp(digest,own_patch_digests[i],SHA256_SIZE)){trusted=1;break;}CloseHandle(file);}
    if(trusted){AcquireSRWLockExclusive(&own_patch_lock);if(own_patch_count<ARRAYSIZE(own_patch_images)){own_patch_images[own_patch_count++]=module;module=NULL;}ReleaseSRWLockExclusive(&own_patch_lock);}
    if(module)FreeLibrary(module);
    return trusted;
}
static int own_patch_target(void *address,SIZE_T length){
    if(!length||length>16)return 0;
    const wchar_t *modules[]={L"kernel32.dll",L"kernel32.dll",L"kernel32.dll",L"kernel32.dll",L"kernel32.dll",L"kernel32.dll",L"ntdll.dll",L"jvm.dll",L"java.dll"};
    const char *names[]={"CreateProcessW","CreateProcessA","CreateProcessAsUserW","WinExec","ExitProcess","TerminateProcess","NtTerminateProcess","JVM_Halt","Java_java_lang_Shutdown_halt0"};
    for(size_t i=0;i<ARRAYSIZE(names);i++){HMODULE module=GetModuleHandleW(modules[i]);if(module&&address==(void *)GetProcAddress(module,names[i]))return 1;}
    return 0;
}
int reinforce2_deny_native_write(void *address,SIZE_T length,void *caller) {
    uintptr_t current=(uintptr_t)address;
    if(!length||!code_owner)return 0;
    if(length>UINTPTR_MAX-current)return 1;
    SIZE_T remaining=length;
    while(remaining){
        MEMORY_BASIC_INFORMATION region;
        if(!VirtualQuery((void *)current,&region,sizeof(region)))return 0;
        SIZE_T available=region.RegionSize-(current-(uintptr_t)region.BaseAddress);
        SIZE_T span=remaining<available?remaining:available;
        if(!span)return 0;
        if(immutable_image_region(&region,current,span)&&!patch_caller_allowed(caller,region.AllocationBase)){
            int patch_target=own_patch_target((void *)current,span);
            int patch_image=patch_target&&own_patch_image(caller);
            int patch_origin=patch_image&&authorize_java_origin&&authorize_java_origin();
            if(patch_origin){
                if(InterlockedIncrement(&own_patch_permits)<=24)fprintf(stderr,"[reinforce2] Authenticated own bounded patch admitted address=%p length=%llu\n",(void *)current,(unsigned long long)span);
                current+=span;remaining-=span;continue;
            }
            if(InterlockedIncrement(&code_blocks)<=24){
                fprintf(stderr,"[reinforce2] Native image code/IAT modification denied address=%p length=%llu caller=%p ownTarget=%d ownImage=%d ownOrigin=%d\n",(void *)current,(unsigned long long)span,caller,patch_target,patch_image,patch_origin);
                fflush(stderr);
            }
            return 1;
        }
        current+=span;remaining-=span;
    }
    return 0;
}
static int own_process_handle(HANDLE process){return process==(HANDLE)-1||GetProcessId(process)==GetCurrentProcessId();}
static BOOL WINAPI guard_protect(LPVOID address,SIZE_T length,DWORD protection,PDWORD old) {
    if(reinforce2_deny_native_write(address,length,__builtin_return_address(0))){SetLastError(ERROR_ACCESS_DENIED);return FALSE;}
    return original_protect(address,length,protection,old);
}
static BOOL WINAPI guard_protect_ex(HANDLE process,LPVOID address,SIZE_T length,DWORD protection,PDWORD old) {
    if(own_process_handle(process)&&reinforce2_deny_native_write(address,length,__builtin_return_address(0))){SetLastError(ERROR_ACCESS_DENIED);return FALSE;}
    return original_protect_ex(process,address,length,protection,old);
}
static NTSTATUS NTAPI guard_nt_protect(HANDLE process,PVOID *address,PSIZE_T length,ULONG protection,PULONG old) {
    if(own_process_handle(process)&&address&&length&&reinforce2_deny_native_write(*address,*length,__builtin_return_address(0)))return DLL_ACCESS_DENIED;
    return original_nt_protect(process,address,length,protection,old);
}
static NTSTATUS NTAPI guard_nt_write(HANDLE process,PVOID address,const VOID *source,SIZE_T length,PSIZE_T written) {
    if(own_process_handle(process)&&reinforce2_deny_native_write(address,length,__builtin_return_address(0))){if(written)*written=0;return DLL_ACCESS_DENIED;}
    return original_nt_write(process,address,source,length,written);
}
static void remove_page_guards(void){
    for(size_t i=0;i<ARRAYSIZE(page_hook_targets);i++)if(page_hook_targets[i]){MH_RemoveHook(page_hook_targets[i]);page_hook_targets[i]=NULL;}
}
static MH_STATUS install_page_guards(HMODULE authority) {
    code_owner=authority;code_ntdll=GetModuleHandleW(L"ntdll.dll");code_kernel=GetModuleHandleW(L"kernel32.dll");
    code_base=GetModuleHandleW(L"kernelbase.dll");code_jvm=GetModuleHandleW(L"jvm.dll");
    HMODULE modules[]={code_kernel,code_kernel,code_ntdll,code_ntdll};
    const char *names[]={"VirtualProtect","VirtualProtectEx","NtProtectVirtualMemory","NtWriteVirtualMemory"};
    void *guards[]={(void *)guard_protect,(void *)guard_protect_ex,(void *)guard_nt_protect,(void *)guard_nt_write};
    void **originals[]={(void **)&original_protect,(void **)&original_protect_ex,(void **)&original_nt_protect,(void **)&original_nt_write};
    MH_STATUS status=MH_OK;
    for(size_t i=0;i<ARRAYSIZE(names);i++){
        void *target=modules[i]?(void *)GetProcAddress(modules[i],names[i]):NULL;
        if(!target){status=MH_ERROR_FUNCTION_NOT_FOUND;break;}
        status=MH_CreateHook(target,guards[i],originals[i]);if(status!=MH_OK)break;page_hook_targets[i]=target;
    }
    for(size_t i=0;status==MH_OK&&i<ARRAYSIZE(names);i++)status=MH_EnableHook(page_hook_targets[i]);
    if(status!=MH_OK)remove_page_guards();
    else fprintf(stderr,"[reinforce2] Native image code/IAT write integrity ready\n");
    return status;
}

static jlong JNICALL disabled_integer(JNIEnv *env, jobject owner, ...) {
    (void)env; (void)owner; return 0;
}
static jfloat JNICALL disabled_float(JNIEnv *env, jobject owner, ...) {
    (void)env; (void)owner; return 0.0f;
}
static jdouble JNICALL disabled_double(JNIEnv *env, jobject owner, ...) {
    (void)env; (void)owner; return 0.0;
}

jint reinforce2_disable_native(JNIEnv *env, jvmtiEnv *environment,
        const struct jvmtiInterface_1_ *api, jclass type) {
    jint status = 0;
    if (api->GetClassStatus(environment, type, &status) != JVMTI_ERROR_NONE) return -1;
    if (!(status & JVMTI_CLASS_STATUS_PREPARED)) return -2;
    jint count = 0, disabled = 0;
    jmethodID *methods = NULL;
    if (api->GetClassMethods(environment, type, &count, &methods) != JVMTI_ERROR_NONE) return -1;
    for (jint i = 0; i < count; ++i) {
        jint modifiers = 0;
        if (api->GetMethodModifiers(environment, methods[i], &modifiers) != JVMTI_ERROR_NONE
                || !(modifiers & 0x0100)) continue;
        jclass declaring = NULL;
        if (api->GetMethodDeclaringClass(environment, methods[i], &declaring) != JVMTI_ERROR_NONE) {
            disabled = -1; break;
        }
        int own = (*env)->IsSameObject(env, declaring, type);
        (*env)->DeleteLocalRef(env, declaring);
        if (!own) continue;
        char *name = NULL, *descriptor = NULL;
        if (api->GetMethodName(environment, methods[i], &name, &descriptor, NULL) != JVMTI_ERROR_NONE) {
            disabled = -1; break;
        }
        const char *result = strrchr(descriptor, ')');
        void *stub = (void *)disabled_integer;
        if (result && result[1] == 'F') stub = (void *)disabled_float;
        if (result && result[1] == 'D') stub = (void *)disabled_double;
        JNINativeMethod binding = {name, descriptor, stub};
        jint error = (*env)->RegisterNatives(env, type, &binding, 1);
        api->Deallocate(environment, (unsigned char *)name);
        api->Deallocate(environment, (unsigned char *)descriptor);
        if (error != JNI_OK) { disabled = -1; break; }
        ++disabled;
    }
    if (methods) api->Deallocate(environment, (unsigned char *)methods);
    return disabled;
}

static int allow_digest(const unsigned char digest[SHA256_SIZE]) {
    if (self_digest_ready && !memcmp(digest, self_digest, SHA256_SIZE)) return 1;
    size_t low = 0, high = ARRAYSIZE(allowed_image_digests);
    while (low < high) {
        size_t middle = low + (high - low) / 2;
        int order = memcmp(digest, allowed_image_digests[middle], SHA256_SIZE);
        if (!order) return 1;
        if (order < 0) high = middle; else low = middle + 1;
    }
    return 0;
}

static int is_drive_path(const wchar_t *path, size_t length) {
    return length >= 3 && path[1] == L':' && (path[2] == L'\\' || path[2] == L'/');
}

static int is_absolute_image_path(const wchar_t *path, size_t length) {
    if (is_drive_path(path, length)) return 1;
    if (length >= 4 && (wmemcmp(path, L"\\??\\", 4) == 0 || wmemcmp(path, L"\\\\?\\", 4) == 0)) {
        return is_drive_path(path + 4, length - 4)
                || (length > 8 && CompareStringOrdinal(path + 4, 4, L"UNC\\", 4, TRUE) == CSTR_EQUAL);
    }
    return length > 2 && path[0] == L'\\' && path[1] == L'\\' && path[2] != L'.' && path[2] != L'?';
}

static int hash_file(HANDLE file, unsigned char result[SHA256_SIZE]) {
    BCRYPT_HASH_HANDLE hash = NULL;
    unsigned char *buffer = (unsigned char *)HeapAlloc(GetProcessHeap(), 0, 16384);
    if (!buffer) return 0;
    if (BCryptCreateHash(sha256, &hash, NULL, 0, NULL, 0, 0) < 0) {
        HeapFree(GetProcessHeap(), 0, buffer);
        return 0;
    }

    DWORD size;
    int success = 0;
    while (ReadFile(file, buffer, 16384, &size, NULL)) {
        if (size == 0) {
            success = BCryptFinishHash(hash, result, SHA256_SIZE, 0) >= 0;
            break;
        }
        if (BCryptHashData(hash, buffer, size, 0) < 0) break;
    }
    BCryptDestroyHash(hash);
    HeapFree(GetProcessHeap(), 0, buffer);
    return success;
}

jstring JNICALL reinforce2_archive_digest(JNIEnv *env, jclass owner, jstring path) {
    (void)owner;
    if (!sha256 || !path) return NULL;
    jsize length = (*env)->GetStringLength(env, path);
    if (length <= 0 || length >= 32767) return NULL;
    wchar_t *name = malloc(((size_t)length + 1) * sizeof(*name));
    if (!name) return NULL;
    (*env)->GetStringRegion(env, path, 0, length, (jchar *)name);
    name[length] = L'\0';
    HANDLE file = INVALID_HANDLE_VALUE;
    if (!(*env)->ExceptionCheck(env) && !wmemchr(name, L'\0', length)
            && is_absolute_image_path(name, length)) {
        file = CreateFileW(name, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE,
                NULL, OPEN_EXISTING, FILE_FLAG_SEQUENTIAL_SCAN, NULL);
    }
    free(name);
    if (file == INVALID_HANDLE_VALUE) return NULL;
    unsigned char digest[SHA256_SIZE];
    int ok = GetFileType(file) == FILE_TYPE_DISK && hash_file(file, digest);
    CloseHandle(file);
    if (!ok) return NULL;
    const char *digits = "0123456789abcdef";
    char hex[SHA256_SIZE * 2 + 1];
    for (size_t i = 0; i < SHA256_SIZE; i++) {
        hex[2 * i] = digits[digest[i] >> 4];
        hex[2 * i + 1] = digits[digest[i] & 15];
    }
    hex[sizeof(hex) - 1] = '\0';
    return (*env)->NewStringUTF(env, hex);
}

static int deny_digest(const unsigned char digest[SHA256_SIZE], const char *entry) {
    if (!allow_digest(digest)) {
        char hex[SHA256_SIZE * 2 + 1];
        for (size_t n = 0; n < SHA256_SIZE; n++) {
            hex[n * 2] = "0123456789ABCDEF"[digest[n] >> 4];
            hex[n * 2 + 1] = "0123456789ABCDEF"[digest[n] & 15];
        }
        hex[sizeof(hex) - 1] = '\0';
        fprintf(stderr, "[reinforce2] DLL image rejected: not in allowlist entry=%s digest=%s\n", entry, hex);
        fflush(stderr);
        return 1;
    }
    return 0;
}

static void capture_render_class(const char *name, jint length, const unsigned char *bytes,
        const char *phase, const char *digest) {
    WCHAR directory[1024] = L"\\\\?\\", path[1024];
    DWORD size = GetTempPathW(1020, directory + 4);
    if (!size || size >= 1020 || directory[5] != L':') return;
    size += 4;
    if (swprintf(directory + size, 1024 - size, L"transcen-class-audit") < 0) return;
    DWORD attributes = GetFileAttributesW(directory);
    if (attributes == INVALID_FILE_ATTRIBUTES || !(attributes & FILE_ATTRIBUTE_DIRECTORY)
            || (attributes & FILE_ATTRIBUTE_REPARSE_POINT)) return;
    const char *simple_name = strrchr(name, '/');
    simple_name = simple_name ? simple_name + 1 : name;
    if (swprintf(path, 1024, L"%ls\\%hs-%hs-%hs.class",
            directory, simple_name, phase, digest) < 0) return;
    HANDLE file = CreateFileW(path, GENERIC_WRITE, FILE_SHARE_READ, NULL,
            CREATE_NEW, FILE_ATTRIBUTE_NORMAL, NULL);
    if (file == INVALID_HANDLE_VALUE) return;
    DWORD written = 0;
    BOOL saved = WriteFile(file, bytes, (DWORD)length, &written, NULL);
    CloseHandle(file);
    if (!saved || written != (DWORD)length) {
        DeleteFileW(path);
        fprintf(stderr, "[reinforce2-class-audit] %s %s capture failed\n", phase, name);
    }
}

void reinforce2_audit_render_class(const char *name, jint length,
        const unsigned char *bytes, const char *phase) {
    static const char *const classes[] = {
        "net/minecraft/client/gui/Gui", "net/minecraft/client/gui/GuiGraphics",
        "net/minecraft/client/gui/components/BossHealthOverlay",
        "net/minecraft/client/renderer/GameRenderer", "net/minecraft/client/renderer/LevelRenderer",
        "net/minecraft/client/renderer/entity/EntityRenderDispatcher",
        "net/minecraft/client/renderer/entity/LivingEntityRenderer",
        "net/minecraft/server/level/ServerBossEvent",
        "net/minecraftforge/client/gui/overlay/ForgeGui"
    };
    if (!sha256 || !name || !bytes || length <= 0) return;
    size_t index = 0;
    while (index < sizeof(classes) / sizeof(classes[0]) && strcmp(classes[index], name)) index++;
    if (index == sizeof(classes) / sizeof(classes[0])) return;

    unsigned char digest[SHA256_SIZE];
    BCRYPT_HASH_HANDLE hash = NULL;
    NTSTATUS status = BCryptCreateHash(sha256, &hash, NULL, 0, NULL, 0, 0);
    if (status >= 0) status = BCryptHashData(hash, (PUCHAR)bytes, (ULONG)length, 0);
    if (status >= 0) status = BCryptFinishHash(hash, digest, sizeof(digest), 0);
    if (hash) BCryptDestroyHash(hash);
    if (status < 0) {
        fprintf(stderr, "[reinforce2-class-audit] %s %s digest unavailable\n", phase, name);
        return;
    }

    char hex[SHA256_SIZE * 2 + 1];
    static const char digits[] = "0123456789ABCDEF";
    for (size_t i = 0; i < SHA256_SIZE; i++) {
        hex[i * 2] = digits[digest[i] >> 4];
        hex[i * 2 + 1] = digits[digest[i] & 15];
    }
    hex[sizeof(hex) - 1] = '\0';
    fprintf(stderr, "[reinforce2-class-audit] %s %s bytes=%d sha256=%s\n",
            phase, name, (int)length, hex);
    capture_render_class(name, length, bytes, phase, hex);
}

static int deny_image(HANDLE file, const char *entry) {
    unsigned char digest[SHA256_SIZE];
    if (hash_file(file, digest)) return deny_digest(digest, entry);
    fprintf(stderr, "[reinforce2] DLL image rejected: unreadable image entry=%s\n", entry);
    fflush(stderr);
    return 1;
}

typedef NTSTATUS (NTAPI *create_thread_fn)(PHANDLE,ACCESS_MASK,POBJECT_ATTRIBUTES,HANDLE,
        PVOID,PVOID,ULONG,SIZE_T,SIZE_T,SIZE_T,PVOID);
static create_thread_fn original_create_thread;
static void *thread_hook;
static volatile LONG thread_blocks;
static SRWLOCK thread_image_lock = SRWLOCK_INIT;
static HMODULE thread_images[256];
static size_t thread_image_count;

static int allowed_thread_entry(void *entry) {
    MEMORY_BASIC_INFORMATION region;
    if (!entry || !VirtualQuery(entry,&region,sizeof(region)) || region.Type!=MEM_IMAGE
            || region.State!=MEM_COMMIT || (region.Protect&(PAGE_GUARD|PAGE_NOACCESS))
            || !(region.Protect&(PAGE_EXECUTE|PAGE_EXECUTE_READ|PAGE_EXECUTE_READWRITE|PAGE_EXECUTE_WRITECOPY)))
        return 0;
    HMODULE module = NULL;
    if (!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS,(LPCWSTR)entry,&module)) return 0;
    AcquireSRWLockShared(&thread_image_lock);
    int allowed=0;
    for(size_t i=0;i<thread_image_count;i++) if(thread_images[i]==module){allowed=1;break;}
    ReleaseSRWLockShared(&thread_image_lock);
    if(allowed){FreeLibrary(module);return 1;}
    WCHAR *path=(WCHAR *)HeapAlloc(GetProcessHeap(),0,32768*sizeof(WCHAR));
    HANDLE file=INVALID_HANDLE_VALUE;
    if(path){
        DWORD size=GetModuleFileNameW(module,path,32768);
        if(size&&size<32768)file=CreateFileW(path,GENERIC_READ,FILE_SHARE_READ,
                NULL,OPEN_EXISTING,FILE_ATTRIBUTE_NORMAL,NULL);
        HeapFree(GetProcessHeap(),0,path);
    }
    unsigned char digest[SHA256_SIZE];
    allowed=file!=INVALID_HANDLE_VALUE&&hash_file(file,digest)&&allow_digest(digest);
    if(file!=INVALID_HANDLE_VALUE)CloseHandle(file);
    if(allowed){
        AcquireSRWLockExclusive(&thread_image_lock);
        int present=0;
        for(size_t i=0;i<thread_image_count;i++)if(thread_images[i]==module){present=1;break;}
        if(!present&&thread_image_count<ARRAYSIZE(thread_images)){
            thread_images[thread_image_count++]=module;
            module=NULL;
        }
        ReleaseSRWLockExclusive(&thread_image_lock);
    }
    if(module)FreeLibrary(module);
    return allowed;
}

static NTSTATUS NTAPI guard_create_thread(PHANDLE thread,ACCESS_MASK access,
        POBJECT_ATTRIBUTES attributes,HANDLE process,PVOID entry,PVOID argument,
        ULONG flags,SIZE_T zero_bits,SIZE_T stack_size,SIZE_T maximum_stack,PVOID options) {
    if(own_process_handle(process)&&!allowed_thread_entry(entry)){
        if(thread)*thread=NULL;
        if(InterlockedIncrement(&thread_blocks)<=24)
        {
            HMODULE image=NULL;
            WCHAR *path=(WCHAR *)HeapAlloc(GetProcessHeap(),0,32768*sizeof(WCHAR));
            if(path)path[0]=0;
            GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS|GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,(LPCWSTR)entry,&image);
            if(image&&path)GetModuleFileNameW(image,path,32768);
            fprintf(stderr,"[reinforce2] Native thread entry rejected by image allowlist address=%p module=%ls",entry,(path&&path[0])?path:L"<private-or-unmapped>");
            HANDLE file=(path&&path[0])?CreateFileW(path,GENERIC_READ,FILE_SHARE_READ,NULL,OPEN_EXISTING,FILE_ATTRIBUTE_NORMAL,NULL):INVALID_HANDLE_VALUE;
            if(path)HeapFree(GetProcessHeap(),0,path);
            unsigned char digest[SHA256_SIZE];
            if(file!=INVALID_HANDLE_VALUE){if(hash_file(file,digest)){fputs(" sha256=",stderr);for(size_t i=0;i<SHA256_SIZE;i++)fprintf(stderr,"%02x",digest[i]);}CloseHandle(file);}
            fputc('\n',stderr);
        }
        return DLL_ACCESS_DENIED;
    }
    return original_create_thread(thread,access,attributes,process,entry,argument,
            flags,zero_bits,stack_size,maximum_stack,options);
}

static MH_STATUS install_thread_guard(HMODULE ntdll) {
    thread_hook=ntdll?(void *)GetProcAddress(ntdll,"NtCreateThreadEx"):NULL;
    if(!thread_hook)return MH_ERROR_FUNCTION_NOT_FOUND;
    MH_STATUS status=MH_CreateHook(thread_hook,(void *)guard_create_thread,(void **)&original_create_thread);
    if(status==MH_OK)status=MH_EnableHook(thread_hook);
    if(status!=MH_OK){MH_RemoveHook(thread_hook);thread_hook=NULL;}
    else fprintf(stderr,"[reinforce2] Native thread executable-image allowlist ready\n");
    return status;
}

typedef NTSTATUS (NTAPI *create_user_process_fn)(PHANDLE,PHANDLE,ACCESS_MASK,ACCESS_MASK,
        POBJECT_ATTRIBUTES,POBJECT_ATTRIBUTES,ULONG,ULONG,PVOID,PVOID,PVOID);
static create_user_process_fn original_create_user_process;
static void *process_hook;
static volatile LONG process_blocks;
static NTSTATUS NTAPI guard_create_user_process(PHANDLE process,PHANDLE thread,
        ACCESS_MASK process_access,ACCESS_MASK thread_access,POBJECT_ATTRIBUTES process_attributes,
        POBJECT_ATTRIBUTES thread_attributes,ULONG process_flags,ULONG thread_flags,
        PVOID parameters,PVOID create_info,PVOID attribute_list){
    if(!authorize_java_origin||!authorize_java_origin()){
        if(process)*process=NULL;if(thread)*thread=NULL;
        if(InterlockedIncrement(&process_blocks)<=32)fprintf(stderr,"[reinforce2] Unverified native process creation denied at NtCreateUserProcess\n");
        return DLL_ACCESS_DENIED;
    }
    return original_create_user_process(process,thread,process_access,thread_access,
            process_attributes,thread_attributes,process_flags,thread_flags,parameters,create_info,attribute_list);
}
static MH_STATUS install_process_guard(HMODULE ntdll){
    process_hook=ntdll?(void *)GetProcAddress(ntdll,"NtCreateUserProcess"):NULL;
    if(!process_hook)return MH_ERROR_FUNCTION_NOT_FOUND;
    MH_STATUS status=MH_CreateHook(process_hook,(void *)guard_create_user_process,(void **)&original_create_user_process);
    if(status==MH_OK)status=MH_EnableHook(process_hook);
    if(status!=MH_OK){MH_RemoveHook(process_hook);process_hook=NULL;}
    else fprintf(stderr,"[reinforce2] NtCreateUserProcess actual-class-context gate ready\n");
    return status;
}

static int install_process_access_policy(void){
    HANDLE token=NULL;DWORD size=0;TOKEN_USER *user=NULL;PSID owner_rights=NULL;
    PSECURITY_DESCRIPTOR original=NULL;PACL old_acl=NULL,new_acl=NULL;DWORD error=ERROR_SUCCESS;
    if(!OpenProcessToken(GetCurrentProcess(),TOKEN_QUERY,&token)){error=GetLastError();goto done;}
    GetTokenInformation(token,TokenUser,NULL,0,&size);
    if(!size){error=GetLastError();goto done;}
    user=HeapAlloc(GetProcessHeap(),0,size);
    if(!user){error=ERROR_NOT_ENOUGH_MEMORY;goto done;}
    if(!GetTokenInformation(token,TokenUser,user,size,&size)){error=GetLastError();goto done;}
    error=GetSecurityInfo(GetCurrentProcess(),SE_KERNEL_OBJECT,DACL_SECURITY_INFORMATION,NULL,NULL,&old_acl,NULL,&original);
    if(error!=ERROR_SUCCESS)goto done;
    if(!old_acl){error=ERROR_INVALID_ACL;goto done;}
    if(!ConvertStringSidToSidW(L"S-1-3-4",&owner_rights)){error=GetLastError();goto done;}
    EXPLICIT_ACCESSW entries[2];ZeroMemory(entries,sizeof(entries));
    entries[0].grfAccessPermissions=PROCESS_TERMINATE|PROCESS_CREATE_THREAD|PROCESS_CREATE_PROCESS|PROCESS_VM_OPERATION|PROCESS_VM_WRITE
            |PROCESS_DUP_HANDLE|PROCESS_SET_INFORMATION|PROCESS_SET_QUOTA|PROCESS_SUSPEND_RESUME|WRITE_DAC|WRITE_OWNER;
    entries[1].grfAccessPermissions=WRITE_DAC|WRITE_OWNER;
    for(size_t i=0;i<ARRAYSIZE(entries);i++){entries[i].grfAccessMode=DENY_ACCESS;entries[i].grfInheritance=NO_INHERITANCE;}
    BuildTrusteeWithSidW(&entries[0].Trustee,user->User.Sid);BuildTrusteeWithSidW(&entries[1].Trustee,owner_rights);
    error=SetEntriesInAclW(2,entries,old_acl,&new_acl);if(error!=ERROR_SUCCESS)goto done;
    error=SetSecurityInfo(GetCurrentProcess(),SE_KERNEL_OBJECT,DACL_SECURITY_INFORMATION|PROTECTED_DACL_SECURITY_INFORMATION,NULL,NULL,new_acl,NULL);
done:
    if(new_acl)LocalFree(new_acl);if(original)LocalFree(original);if(owner_rights)LocalFree(owner_rights);
    if(user)HeapFree(GetProcessHeap(),0,user);if(token)CloseHandle(token);
    if(error!=ERROR_SUCCESS){fprintf(stderr,"[reinforce2] Process access policy FAILED win32=%lu\n",error);return 0;}
    fprintf(stderr,"[reinforce2] Process access policy ready: new same-user termination/VM-write/operation/create-thread/duplicate/set-info/ACL-write handles denied; launcher query/read/wait retained; pre-existing handles and debug privilege NOT revoked\n");
    return 1;
}

jboolean JNICALL reinforce2_deny_image_bytes(JNIEnv *env, jclass owner, jbyteArray image) {
    (void)owner;
    if (!sha256 || !image) return JNI_FALSE;
    jsize length = (*env)->GetArrayLength(env, image);
    if (length < 64) return JNI_FALSE;
    jbyte prefix[2];
    (*env)->GetByteArrayRegion(env, image, 0, sizeof(prefix), prefix);
    if (prefix[0] != 'M' || prefix[1] != 'Z') return JNI_FALSE;

    unsigned char digest[SHA256_SIZE];
    jbyte *bytes = (*env)->GetByteArrayElements(env, image, NULL);
    if (!bytes) return JNI_TRUE;
    BCRYPT_HASH_HANDLE hash = NULL;
    NTSTATUS status = BCryptCreateHash(sha256, &hash, NULL, 0, NULL, 0, 0);
    if (status >= 0) status = BCryptHashData(hash, (PUCHAR)bytes, (ULONG)length, 0);
    if (status >= 0) status = BCryptFinishHash(hash, digest, sizeof(digest), 0);
    if (hash) BCryptDestroyHash(hash);
    (*env)->ReleaseByteArrayElements(env, image, bytes, JNI_ABORT);
    return status < 0 || deny_digest(digest, "PE-bytes") ? JNI_TRUE : JNI_FALSE;
}

static HANDLE open_requested_image(const UNICODE_STRING *name, int *must_validate) {
    *must_validate = 0;
    if (!name || !name->Buffer || name->Length % sizeof(wchar_t)) return INVALID_HANDLE_VALUE;
    size_t length = name->Length / sizeof(wchar_t);
    if (!length || wmemchr(name->Buffer, L'\0', length))
        return INVALID_HANDLE_VALUE;

    wchar_t *path = HeapAlloc(GetProcessHeap(), 0, (length + 1) * sizeof(wchar_t));
    if (!path) return INVALID_HANDLE_VALUE;
    memcpy(path, name->Buffer, name->Length);
    path[length] = L'\0';
    if (!is_absolute_image_path(path, length)) {
        HMODULE existing = GetModuleHandleW(path);
        HeapFree(GetProcessHeap(), 0, path);
        if (!existing) return INVALID_HANDLE_VALUE;
        *must_validate = 1;
        path = HeapAlloc(GetProcessHeap(), 0, 32768 * sizeof(wchar_t));
        if (!path) return INVALID_HANDLE_VALUE;
        DWORD count = GetModuleFileNameW(existing, path, 32768);
        if (!count || count >= 32768) { HeapFree(GetProcessHeap(), 0, path); return INVALID_HANDLE_VALUE; }
        length = count;
    }
    *must_validate = 1;
    if (length >= 4 && wmemcmp(path, L"\\??\\", 4) == 0) {
        path[1] = L'\\';
        path[2] = L'?';
    }
    HANDLE file = CreateFileW(path, GENERIC_READ, FILE_SHARE_READ, NULL, OPEN_EXISTING,
            FILE_FLAG_SEQUENTIAL_SCAN, NULL);
    HeapFree(GetProcessHeap(), 0, path);
    if (file != INVALID_HANDLE_VALUE && GetFileType(file) != FILE_TYPE_DISK) {
        CloseHandle(file);
        return INVALID_HANDLE_VALUE;
    }
    return file;
}

static NTSTATUS NTAPI guard_load_dll(PWSTR search, PULONG flags, PUNICODE_STRING name, PVOID *module) {
    DWORD caller_error = GetLastError();
    int must_validate;
    HANDLE file = open_requested_image(name, &must_validate);
    if (file != INVALID_HANDLE_VALUE) {
        int denied = deny_image(file, "LdrLoadDll");
        CloseHandle(file);
        if (denied) {
            note_denied_load();
            if (module) *module = NULL;
            SetLastError(caller_error);
            return DLL_ACCESS_DENIED;
        }
    } else if (must_validate) {
        note_denied_load();
        if (module) *module = NULL;
        SetLastError(caller_error);
        return DLL_ACCESS_DENIED;
    }
    SetLastError(caller_error);
    return original_load_dll(search, flags, name, module);
}

static NTSTATUS NTAPI guard_create_section(PHANDLE section, ACCESS_MASK access,
        POBJECT_ATTRIBUTES object, PLARGE_INTEGER size, ULONG protection, ULONG attributes, HANDLE file) {
    if ((attributes & SEC_IMAGE) && file && file != INVALID_HANDLE_VALUE) {
        DWORD caller_error = GetLastError();

        HANDLE image = ReOpenFile(file, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE,
                FILE_FLAG_SEQUENTIAL_SCAN);
        if (image != INVALID_HANDLE_VALUE) {
            int denied = deny_image(image, "NtCreateSection");
            CloseHandle(image);
            if (denied) {
                note_denied_load();
                if (section) *section = NULL;
                SetLastError(caller_error);
                return DLL_ACCESS_DENIED;
            }
        } else {
            note_denied_load();
            if (section) *section = NULL;
            SetLastError(caller_error);
            fprintf(stderr, "[reinforce2] DLL image rejected: cannot inspect section file\n");
            fflush(stderr);
            return DLL_ACCESS_DENIED;
        }
        SetLastError(caller_error);
    }
    return original_create_section(section, access, object, size, protection, attributes, file);
}

static jvmtiError JNICALL guard_relinquish(jvmtiEnv *environment, const jvmtiCapabilities *capabilities) {
    if (capabilities && is_owned(environment) && (capabilities->can_retransform_classes ||
            capabilities->can_generate_all_class_hook_events || capabilities->can_generate_native_method_bind_events ||
            capabilities->can_get_bytecodes || capabilities->can_get_constant_pool ||
            capabilities->can_redefine_classes || capabilities->can_tag_objects)) {
        return JVMTI_ERROR_ACCESS_DENIED;
    }
    return original_relinquish(environment, capabilities);
}

int reinforce2_install(const struct jvmtiInterface_1_ *api,
        int (*owns_environment)(jvmtiEnv *),int (*authorize_origin)(void)) {
    void *relinquish = (void *)api->RelinquishCapabilities;
    HMODULE ntdll = GetModuleHandleW(L"ntdll.dll");
    void *loader = ntdll ? (void *)GetProcAddress(ntdll, "LdrLoadDll") : NULL;
    void *section = ntdll ? (void *)GetProcAddress(ntdll, "NtCreateSection") : NULL;
    is_owned = owns_environment;
    authorize_java_origin=authorize_origin;
    denied_load_tls = TlsAlloc();
    if (denied_load_tls == TLS_OUT_OF_INDEXES) return 0;
    if (!loader || !section || BCryptOpenAlgorithmProvider(&sha256, BCRYPT_SHA256_ALGORITHM, NULL, 0) < 0)
        return 0;
    HMODULE own_module = NULL;
    wchar_t *own_path = HeapAlloc(GetProcessHeap(), 0, 32768 * sizeof(wchar_t));
    if (!own_path || !GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
            (LPCWSTR)(uintptr_t)&reinforce2_install, &own_module)) {
        if (own_path) HeapFree(GetProcessHeap(), 0, own_path);
        return 0;
    }
    DWORD own_length = GetModuleFileNameW(own_module, own_path, 32768);
    HANDLE own_file = own_length && own_length < 32768 ? CreateFileW(own_path, GENERIC_READ,
            FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, 0, NULL) : INVALID_HANDLE_VALUE;
    HeapFree(GetProcessHeap(), 0, own_path);
    self_digest_ready = own_file != INVALID_HANDLE_VALUE && hash_file(own_file, self_digest);
    if (own_file != INVALID_HANDLE_VALUE) CloseHandle(own_file);
    if (!self_digest_ready) return 0;

    MH_STATUS status = install_page_guards(own_module);
    if(status==MH_OK)status=install_window_guards();
    if(status==MH_OK)status=install_thread_guard(ntdll);
    if(status==MH_OK)status=install_process_guard(ntdll);
    if(status==MH_OK)status=MH_CreateHook(relinquish, (void *)guard_relinquish, (void **)&original_relinquish);
    if (status == MH_OK) {
        status = MH_CreateHook(loader, (void *)guard_load_dll, (void **)&original_load_dll);
    }
    if (status == MH_OK) status = MH_CreateHook(section, (void *)guard_create_section, (void **)&original_create_section);
    if (status == MH_OK) status = MH_EnableHook(loader);
    if (status == MH_OK) status = MH_EnableHook(section);
    if (status == MH_OK) status = MH_EnableHook(relinquish);
    if (status != MH_OK) {
        remove_window_guards();
        if(thread_hook){MH_RemoveHook(thread_hook);thread_hook=NULL;}
        if(process_hook){MH_RemoveHook(process_hook);process_hook=NULL;}
        remove_page_guards();
        if (original_create_section) MH_RemoveHook(section);
        if (original_load_dll) MH_RemoveHook(loader);
        if (original_relinquish) MH_RemoveHook(relinquish);
        if (sha256) BCryptCloseAlgorithmProvider(sha256, 0);
        fprintf(stderr, "[reinforce2] Native guard installation failed status=%d\n", status);
        return 0;
    }
    if(!install_process_access_policy())return 0;
    fprintf(stderr, "[reinforce2] JVMTI capability guard ready, DLL allow entries=%zu plus own image; unknown images denied\n", ARRAYSIZE(allowed_image_digests));
    return 1;
}

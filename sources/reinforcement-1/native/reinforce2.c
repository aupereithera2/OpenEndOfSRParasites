#include <windows.h>
#include <winternl.h>
#include <tlhelp32.h>
#include <bcrypt.h>
#include <stdio.h>
#include <string.h>
#include <wchar.h>
#include <stdint.h>
#include <aclapi.h>
#include <sddl.h>
#include <wintrust.h>
#include <softpub.h>
#include <mscat.h>
#include "MinHook.h"
#include "reinforce2.h"
#include "reinforce2-allowlist.h"
#include "own_patch_authority.h"
#include "transcen_nirvana.h"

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
static void *exit_hook_targets[3];
static void *legacy_halt0;
static volatile LONG exit_blocks,legacy_exit_reports;
static DWORD denied_load_tls = TLS_OUT_OF_INDEXES;
static DWORD restart_spawn_tls = TLS_OUT_OF_INDEXES;
static DWORD uiaccess_spawn_tls = TLS_OUT_OF_INDEXES;
static DWORD auto_trust_tls = TLS_OUT_OF_INDEXES;
static DWORD exec_guard_tls = TLS_OUT_OF_INDEXES;
static DWORD proc_guard_tls = TLS_OUT_OF_INDEXES;
static volatile LONG restart_window_sealed;
static volatile LONG restart_child_launched;
static unsigned char restart_secret[SHA256_SIZE];
static int restart_secret_ready;
static volatile LONG restart_verified_cache;
static int release_flags;
static volatile LONG release_configured;
static unsigned char *additional_digests;
static size_t additional_digest_count;
static wchar_t **additional_paths;
static size_t *additional_path_lengths;
static size_t additional_path_count;

static size_t canonicalize_dos_path(const wchar_t *input, size_t length, wchar_t *out, size_t cap);
static int has_trusted_system_or_jdk_path(const wchar_t *canon, size_t clen);
static int allowed_thread_entry(void *entry);

int reinforce2_is_configured(void){return InterlockedCompareExchange(&release_configured,0,0)!=0;}

int reinforce2_configure_raw(int flags, const unsigned char *digests, size_t digest_count,
        const wchar_t *const *paths, size_t path_count){
    if(InterlockedCompareExchange(&release_configured,1,0)!=0)return 0;
    if(flags<0||(flags&~63)||digest_count>1024||path_count>512)return 0;
    if(digest_count&&digests){
        additional_digests=HeapAlloc(GetProcessHeap(),0,digest_count*SHA256_SIZE);
        if(!additional_digests)return 0;
        memcpy(additional_digests,digests,digest_count*SHA256_SIZE);
        additional_digest_count=digest_count;
    }
    if(path_count&&paths){
        additional_paths=HeapAlloc(GetProcessHeap(),HEAP_ZERO_MEMORY,path_count*sizeof(wchar_t *));
        additional_path_lengths=HeapAlloc(GetProcessHeap(),HEAP_ZERO_MEMORY,path_count*sizeof(size_t));
        wchar_t *canon=HeapAlloc(GetProcessHeap(),0,32768*sizeof(wchar_t));
        if(!additional_paths||!additional_path_lengths||!canon){
            if(canon)HeapFree(GetProcessHeap(),0,canon);
            return 0;
        }
        size_t stored=0;
        for(size_t i=0;i<path_count;i++){
            if(!paths[i]||!paths[i][0])continue;
            size_t len=wcslen(paths[i]);
            if(len==0||len>=32760)continue;
            size_t clen=canonicalize_dos_path(paths[i],len,canon,32768);
            if(!clen)continue;
            wchar_t *copy=HeapAlloc(GetProcessHeap(),0,(clen+1)*sizeof(wchar_t));
            if(!copy)continue;
            memcpy(copy,canon,(clen+1)*sizeof(wchar_t));
            additional_paths[stored]=copy;
            additional_path_lengths[stored]=clen;
            stored++;
        }
        HeapFree(GetProcessHeap(),0,canon);
        additional_path_count=stored;
    }
    release_flags=flags;
    fprintf(stderr,"[transcen-config] Immutable native startup flags=%d additionalSHA256=%zu additionalPaths=%zu builtinPaths=%zu\n",
            release_flags,additional_digest_count,additional_path_count,ARRAYSIZE(allowed_image_paths));
    return 1;
}

int reinforce2_configure(JNIEnv *env,jint flags,jbyteArray digests,jobjectArray extra_paths){
    if(InterlockedCompareExchange(&release_configured,0,0)!=0)return 1;
    if(flags<0||(flags&~63)||!digests)return 0;
    jsize length=(*env)->GetArrayLength(env,digests);
    if(length<0||length%SHA256_SIZE||length>32768)return 0;
    unsigned char *raw_digests=NULL;
    if(length){
        raw_digests=HeapAlloc(GetProcessHeap(),0,(size_t)length);
        if(!raw_digests)return 0;
        (*env)->GetByteArrayRegion(env,digests,0,length,(jbyte *)raw_digests);
        if((*env)->ExceptionCheck(env)){HeapFree(GetProcessHeap(),0,raw_digests);return 0;}
    }
    jsize pcount=extra_paths?(*env)->GetArrayLength(env,extra_paths):0;
    if(pcount<0||pcount>512){if(raw_digests)HeapFree(GetProcessHeap(),0,raw_digests);return 0;}
    wchar_t **raw_paths=NULL;
    size_t valid_paths=0;
    if(pcount>0){
        raw_paths=HeapAlloc(GetProcessHeap(),HEAP_ZERO_MEMORY,(size_t)pcount*sizeof(wchar_t *));
        if(!raw_paths){if(raw_digests)HeapFree(GetProcessHeap(),0,raw_digests);return 0;}
        for(jsize i=0;i<pcount;i++){
            jstring item=(jstring)(*env)->GetObjectArrayElement(env,extra_paths,i);
            if(!item)continue;
            jsize slen=(*env)->GetStringLength(env,item);
            if(slen>0&&slen<4096){
                wchar_t *w=HeapAlloc(GetProcessHeap(),0,((size_t)slen+1)*sizeof(wchar_t));
                if(w){
                    (*env)->GetStringRegion(env,item,0,slen,(jchar *)w);
                    w[slen]=L'\0';
                    if(!(*env)->ExceptionCheck(env)&&!wmemchr(w,L'\0',(size_t)slen)){
                        raw_paths[valid_paths++]=w;
                    }else{
                        HeapFree(GetProcessHeap(),0,w);
                    }
                }
            }
            (*env)->DeleteLocalRef(env,item);
        }
    }
    int ok=reinforce2_configure_raw(flags,raw_digests,(size_t)length/SHA256_SIZE,(const wchar_t *const *)raw_paths,valid_paths);
    if(raw_digests)HeapFree(GetProcessHeap(),0,raw_digests);
    if(raw_paths){
        for(size_t i=0;i<valid_paths;i++)HeapFree(GetProcessHeap(),0,raw_paths[i]);
        HeapFree(GetProcessHeap(),0,raw_paths);
    }
    return ok;
}
int reinforce2_configuration_flags(void){return release_flags;}
void reinforce2_get_additional_config(const unsigned char **out_digests, size_t *out_digest_count,
        const wchar_t *const **out_paths, size_t *out_path_count){
    if(out_digests)*out_digests=additional_digests;
    if(out_digest_count)*out_digest_count=additional_digest_count;
    if(out_paths)*out_paths=(const wchar_t *const *)additional_paths;
    if(out_path_count)*out_path_count=additional_path_count;
}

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
typedef LPVOID (WINAPI *alloc_fn)(LPVOID,SIZE_T,DWORD,DWORD);
typedef LPVOID (WINAPI *alloc_ex_fn)(HANDLE,LPVOID,SIZE_T,DWORD,DWORD);
typedef NTSTATUS (NTAPI *nt_alloc_fn)(HANDLE,PVOID *,ULONG_PTR,PSIZE_T,ULONG,ULONG);
typedef NTSTATUS (NTAPI *nt_alloc_ex_fn)(HANDLE,PVOID *,PSIZE_T,ULONG,ULONG,PVOID,ULONG);
typedef NTSTATUS (NTAPI *nt_map_view_fn)(HANDLE,HANDLE,PVOID *,ULONG_PTR,SIZE_T,PLARGE_INTEGER,PSIZE_T,ULONG,ULONG,ULONG);
typedef NTSTATUS (NTAPI *nt_map_view_ex_fn)(HANDLE,HANDLE,PVOID *,PLARGE_INTEGER,PSIZE_T,ULONG,ULONG,PVOID,ULONG);
typedef PVOID (WINAPI *virtual_alloc2_fn)(HANDLE,PVOID,SIZE_T,ULONG,ULONG,PVOID,ULONG);
typedef LPVOID (WINAPI *map_view_ex_fn)(HANDLE,DWORD,DWORD,DWORD,SIZE_T,LPVOID);
typedef HANDLE (WINAPI *heap_create_fn)(DWORD,SIZE_T,SIZE_T);
typedef FARPROC (WINAPI *get_proc_address_fn)(HMODULE,LPCSTR);
static protect_fn original_protect;
static protect_ex_fn original_protect_ex;
static nt_protect_fn original_nt_protect;
static nt_write_fn original_nt_write;
static alloc_fn original_alloc;
static alloc_ex_fn original_alloc_ex;
static nt_alloc_fn original_nt_alloc;
static nt_alloc_ex_fn original_nt_alloc_ex;
static nt_map_view_fn original_nt_map_view;
static nt_map_view_ex_fn original_nt_map_view_ex;
static virtual_alloc2_fn original_virtual_alloc2;
static map_view_ex_fn original_map_view_ex;
static heap_create_fn original_heap_create;
static get_proc_address_fn original_get_proc_address;
static void *page_hook_targets[7];
static void *extra_page_hook_targets[7];
static volatile LONG proc_blocks;
static HMODULE code_owner,code_ntdll,code_kernel,code_base,code_jvm;
static SRWLOCK own_patch_lock=SRWLOCK_INIT;
static HMODULE own_patch_images[8];
static size_t own_patch_count;
static volatile LONG own_patch_permits;
static volatile LONG code_blocks;
static SRWLOCK exec_os_lock=SRWLOCK_INIT;
static HMODULE exec_os_images[128];
static size_t exec_os_count;
static volatile LONG exec_blocks;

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
    const wchar_t *modules[]={L"kernel32.dll",L"kernel32.dll",L"kernel32.dll",L"kernel32.dll",L"kernel32.dll"};
    const char *names[]={"CreateProcessW","CreateProcessA","CreateProcessAsUserW","WinExec","TerminateProcess"};
    for(size_t i=0;i<ARRAYSIZE(names);i++){HMODULE module=GetModuleHandleW(modules[i]);if(module&&address==(void *)GetProcAddress(module,names[i]))return 1;}
    return 0;
}
int reinforce2_deny_native_write(void *address,SIZE_T length,void *caller) {
    uintptr_t current=(uintptr_t)address;
    if(!length||!code_owner)return 0;
    if(length>UINTPTR_MAX-current)return 1;
    if(exit_hook_targets[0]){
        int replaced=address==exit_hook_targets[0]||address==exit_hook_targets[1]||address==exit_hook_targets[2]||(legacy_halt0&&address==legacy_halt0);
        if(replaced&&own_patch_image(caller)){
            if(InterlockedIncrement(&legacy_exit_reports)<=16)fprintf(stderr,"[reinforce2] Legacy return-based shutdown patch superseded by installed guard address=%p length=%llu\n",address,(unsigned long long)length);
            return 1;
        }
    }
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
static int is_exec_protection(DWORD protection){
    DWORD base=protection&0xff;
    return base==PAGE_EXECUTE||base==PAGE_EXECUTE_READ||base==PAGE_EXECUTE_READWRITE||base==PAGE_EXECUTE_WRITECOPY;
}
static int exec_os_image_allowed(void *addr){
    HMODULE module=NULL;
    if(!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS,(LPCWSTR)addr,&module)||!module)return 0;
    int trusted=0;
    AcquireSRWLockShared(&exec_os_lock);
    for(size_t i=0;i<exec_os_count;i++)if(exec_os_images[i]==module){trusted=1;break;}
    ReleaseSRWLockShared(&exec_os_lock);
    if(trusted){FreeLibrary(module);return 1;}
    WCHAR *raw=(WCHAR *)HeapAlloc(GetProcessHeap(),0,32768*sizeof(WCHAR));
    WCHAR *canon=(WCHAR *)HeapAlloc(GetProcessHeap(),0,32768*sizeof(WCHAR));
    if(raw&&canon){
        DWORD n=GetModuleFileNameW(module,raw,32768);
        if(n&&n<32768){
            size_t clen=canonicalize_dos_path(raw,n,canon,32768);
            if(clen&&has_trusted_system_or_jdk_path(canon,clen))trusted=1;
        }
    }
    if(raw)HeapFree(GetProcessHeap(),0,raw);
    if(canon)HeapFree(GetProcessHeap(),0,canon);
    if(trusted){
        AcquireSRWLockExclusive(&exec_os_lock);
        int present=0;
        for(size_t i=0;i<exec_os_count;i++)if(exec_os_images[i]==module){present=1;break;}
        if(!present&&exec_os_count<ARRAYSIZE(exec_os_images)){exec_os_images[exec_os_count++]=module;module=NULL;}
        ReleaseSRWLockExclusive(&exec_os_lock);
    }
    if(module)FreeLibrary(module);
    return trusted;
}

static int caller_stack_explicitly_allowed(void *direct_caller, int require_java_for_third_party,
        void **out_caller, int *out_is_img) {
    if (out_caller) *out_caller = direct_caller;
    if (out_is_img) *out_is_img = 0;
    if (!direct_caller || !code_owner) return 0;

    MEMORY_BASIC_INFORMATION origin;
    if (!VirtualQuery(direct_caller, &origin, sizeof(origin))) return 0;

    void *real_caller = direct_caller;
    if (origin.Type == MEM_IMAGE) {
        void *mod = origin.AllocationBase;
        if (mod == code_owner || mod == code_jvm) {
            if (out_is_img) *out_is_img = 1;
            return 1;
        }
        if (mod == code_ntdll || mod == code_kernel || mod == code_base) {
            PVOID frames[24];
            USHORT count = RtlCaptureStackBackTrace(1, ARRAYSIZE(frames), frames, NULL);
            real_caller = NULL;
            int left_guard_wrapper = 0;
            for (USHORT i = 0; i < count; i++) {
                MEMORY_BASIC_INFORMATION fm;
                if (!frames[i] || !VirtualQuery(frames[i], &fm, sizeof(fm))) return 0;
                if (fm.Type == MEM_IMAGE) {
                    void *fm_mod = fm.AllocationBase;
                    if (fm_mod == code_owner) {
                        if (!left_guard_wrapper) continue;
                        if (out_caller) *out_caller = frames[i];
                        if (out_is_img) *out_is_img = 1;
                        return 1;
                    }
                    left_guard_wrapper = 1;
                    if (fm_mod == code_jvm) {
                        if (out_caller) *out_caller = frames[i];
                        if (out_is_img) *out_is_img = 1;
                        return 1;
                    }
                    if (fm_mod == code_ntdll || fm_mod == code_kernel || fm_mod == code_base) continue;
                    real_caller = frames[i];
                    break;
                }

                if (out_caller) *out_caller = frames[i];
                if (out_is_img) *out_is_img = 0;
                return 0;
            }

            if (!real_caller) {
                if (out_is_img) *out_is_img = 1;
                return 1;
            }
        }
    }

    if (out_caller) *out_caller = real_caller;
    MEMORY_BASIC_INFORMATION mbi;
    if (!VirtualQuery(real_caller, &mbi, sizeof(mbi))) return 0;
    int is_img = (mbi.Type == MEM_IMAGE) ? 1 : 0;
    if (out_is_img) *out_is_img = is_img;
    if (!is_img) return 0;

    void *mod = mbi.AllocationBase;
    if (mod == code_owner || mod == code_jvm) return 1;
    if (exec_os_image_allowed(real_caller)) return 1;
    if (allowed_thread_entry(real_caller)) {
        if (!require_java_for_third_party) return 1;
        if (authorize_java_origin) {
            if (exec_guard_tls != TLS_OUT_OF_INDEXES) TlsSetValue(exec_guard_tls, (void *)1);
            int ok = authorize_java_origin();
            if (exec_guard_tls != TLS_OUT_OF_INDEXES) TlsSetValue(exec_guard_tls, NULL);
            if (ok) return 1;
        }
    }
    return 0;
}

static int deny_exec_memory_op(const char *entry,void *address,SIZE_T length,DWORD protection,void *direct_caller){
    if(!is_exec_protection(protection)||(release_flags&TRANSCEN_WEAK_DLL)||!code_owner)return 0;
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES&&TlsGetValue(exec_guard_tls)!=NULL)return 0;
    void *real_caller=direct_caller;
    int is_img=0;
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES)TlsSetValue(exec_guard_tls,(void *)1);
    int allowed=caller_stack_explicitly_allowed(direct_caller,1,&real_caller,&is_img);
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES)TlsSetValue(exec_guard_tls,NULL);
    if(allowed)return 0;
    note_denied_load();
    if(InterlockedIncrement(&exec_blocks)<=32){
        fprintf(stderr,"[reinforce2] Executable memory operation denied entry=%s addr=%p len=%llu prot=0x%lx caller=%p image=%d\n",
                entry,address,(unsigned long long)length,(unsigned long)protection,real_caller,is_img);
        fflush(stderr);
    }
    return 1;
}
static BOOL WINAPI guard_protect(LPVOID address,SIZE_T length,DWORD protection,PDWORD old) {
    void *caller=__builtin_return_address(0);
    if(reinforce2_deny_native_write(address,length,caller)||(is_exec_protection(protection)&&!(release_flags&TRANSCEN_WEAK_DLL)&&deny_exec_memory_op("VirtualProtect",address,length,protection,caller))){SetLastError(ERROR_ACCESS_DENIED);return FALSE;}
    void *prev=exec_guard_tls!=TLS_OUT_OF_INDEXES?TlsGetValue(exec_guard_tls):NULL;
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES&&!prev)TlsSetValue(exec_guard_tls,(void *)1);
    BOOL res=original_protect(address,length,protection,old);
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES&&!prev)TlsSetValue(exec_guard_tls,NULL);
    return res;
}
static BOOL WINAPI guard_protect_ex(HANDLE process,LPVOID address,SIZE_T length,DWORD protection,PDWORD old) {
    void *caller=__builtin_return_address(0);
    if(own_process_handle(process)&&(reinforce2_deny_native_write(address,length,caller)||(is_exec_protection(protection)&&!(release_flags&TRANSCEN_WEAK_DLL)&&deny_exec_memory_op("VirtualProtectEx",address,length,protection,caller)))){SetLastError(ERROR_ACCESS_DENIED);return FALSE;}
    void *prev=exec_guard_tls!=TLS_OUT_OF_INDEXES?TlsGetValue(exec_guard_tls):NULL;
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES&&!prev)TlsSetValue(exec_guard_tls,(void *)1);
    BOOL res=original_protect_ex(process,address,length,protection,old);
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES&&!prev)TlsSetValue(exec_guard_tls,NULL);
    return res;
}
static NTSTATUS NTAPI guard_nt_protect(HANDLE process,PVOID *address,PSIZE_T length,ULONG protection,PULONG old) {
    void *caller=__builtin_return_address(0);
    if(own_process_handle(process)&&address&&length&&(reinforce2_deny_native_write(*address,*length,caller)||(is_exec_protection(protection)&&!(release_flags&TRANSCEN_WEAK_DLL)&&deny_exec_memory_op("NtProtectVirtualMemory",*address,*length,protection,caller))))return DLL_ACCESS_DENIED;
    return original_nt_protect(process,address,length,protection,old);
}
static NTSTATUS NTAPI guard_nt_write(HANDLE process,PVOID address,const VOID *source,SIZE_T length,PSIZE_T written) {
    if(own_process_handle(process)&&reinforce2_deny_native_write(address,length,__builtin_return_address(0))){if(written)*written=0;return DLL_ACCESS_DENIED;}
    return original_nt_write(process,address,source,length,written);
}
static LPVOID WINAPI guard_alloc(LPVOID address,SIZE_T length,DWORD alloc_type,DWORD protection) {
    if(is_exec_protection(protection)&&!(release_flags&TRANSCEN_WEAK_DLL)&&deny_exec_memory_op("VirtualAlloc",address,length,protection,__builtin_return_address(0))){SetLastError(ERROR_ACCESS_DENIED);return NULL;}
    void *prev=exec_guard_tls!=TLS_OUT_OF_INDEXES?TlsGetValue(exec_guard_tls):NULL;
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES&&!prev)TlsSetValue(exec_guard_tls,(void *)1);
    LPVOID res=original_alloc(address,length,alloc_type,protection);
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES&&!prev)TlsSetValue(exec_guard_tls,NULL);
    return res;
}
static LPVOID WINAPI guard_alloc_ex(HANDLE process,LPVOID address,SIZE_T length,DWORD alloc_type,DWORD protection) {
    if(is_exec_protection(protection)&&!(release_flags&TRANSCEN_WEAK_DLL)&&own_process_handle(process)&&deny_exec_memory_op("VirtualAllocEx",address,length,protection,__builtin_return_address(0))){SetLastError(ERROR_ACCESS_DENIED);return NULL;}
    void *prev=exec_guard_tls!=TLS_OUT_OF_INDEXES?TlsGetValue(exec_guard_tls):NULL;
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES&&!prev)TlsSetValue(exec_guard_tls,(void *)1);
    LPVOID res=original_alloc_ex(process,address,length,alloc_type,protection);
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES&&!prev)TlsSetValue(exec_guard_tls,NULL);
    return res;
}
static NTSTATUS NTAPI guard_nt_alloc(HANDLE process,PVOID *address,ULONG_PTR zero_bits,PSIZE_T length,ULONG alloc_type,ULONG protection) {
    if(is_exec_protection(protection)&&!(release_flags&TRANSCEN_WEAK_DLL)&&own_process_handle(process)&&deny_exec_memory_op("NtAllocateVirtualMemory",address?*address:NULL,length?*length:0,protection,__builtin_return_address(0)))return DLL_ACCESS_DENIED;
    return original_nt_alloc(process,address,zero_bits,length,alloc_type,protection);
}
static NTSTATUS NTAPI guard_nt_alloc_ex(HANDLE process,PVOID *address,PSIZE_T length,ULONG alloc_type,ULONG protection,PVOID ext,ULONG ext_count) {
    if(is_exec_protection(protection)&&!(release_flags&TRANSCEN_WEAK_DLL)&&own_process_handle(process)&&deny_exec_memory_op("NtAllocateVirtualMemoryEx",address?*address:NULL,length?*length:0,protection,__builtin_return_address(0)))return DLL_ACCESS_DENIED;
    return original_nt_alloc_ex(process,address,length,alloc_type,protection,ext,ext_count);
}
static NTSTATUS NTAPI guard_nt_map_view(HANDLE section,HANDLE process,PVOID *base,ULONG_PTR zero_bits,SIZE_T commit_size,
        PLARGE_INTEGER offset,PSIZE_T view_size,ULONG inherit,ULONG alloc_type,ULONG protection) {
    if(is_exec_protection(protection)&&!(release_flags&TRANSCEN_WEAK_DLL)&&own_process_handle(process)&&deny_exec_memory_op("NtMapViewOfSection",base?*base:NULL,view_size?*view_size:commit_size,protection,__builtin_return_address(0)))return DLL_ACCESS_DENIED;
    return original_nt_map_view(section,process,base,zero_bits,commit_size,offset,view_size,inherit,alloc_type,protection);
}
static NTSTATUS NTAPI guard_nt_map_view_ex(HANDLE section,HANDLE process,PVOID *base,PLARGE_INTEGER offset,
        PSIZE_T view_size,ULONG alloc_type,ULONG protection,PVOID ext,ULONG ext_count) {
    if(is_exec_protection(protection)&&!(release_flags&TRANSCEN_WEAK_DLL)&&own_process_handle(process)&&deny_exec_memory_op("NtMapViewOfSectionEx",base?*base:NULL,view_size?*view_size:0,protection,__builtin_return_address(0)))return DLL_ACCESS_DENIED;
    return original_nt_map_view_ex(section,process,base,offset,view_size,alloc_type,protection,ext,ext_count);
}
static PVOID WINAPI guard_virtual_alloc2(HANDLE process,PVOID base,SIZE_T size,ULONG alloc_type,ULONG protection,PVOID ext,ULONG ext_count) {
    if(is_exec_protection(protection)&&!(release_flags&TRANSCEN_WEAK_DLL)&&(!process||own_process_handle(process))&&deny_exec_memory_op("VirtualAlloc2",base,size,protection,__builtin_return_address(0))){SetLastError(ERROR_ACCESS_DENIED);return NULL;}
    void *prev=exec_guard_tls!=TLS_OUT_OF_INDEXES?TlsGetValue(exec_guard_tls):NULL;
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES&&!prev)TlsSetValue(exec_guard_tls,(void *)1);
    PVOID res=original_virtual_alloc2(process,base,size,alloc_type,protection,ext,ext_count);
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES&&!prev)TlsSetValue(exec_guard_tls,NULL);
    return res;
}
static LPVOID WINAPI guard_map_view_ex(HANDLE mapping,DWORD access,DWORD off_hi,DWORD off_lo,SIZE_T bytes,LPVOID base) {
    if((access&FILE_MAP_EXECUTE)&&!(release_flags&TRANSCEN_WEAK_DLL)&&deny_exec_memory_op("MapViewOfFileEx",base,bytes,PAGE_EXECUTE_READ,__builtin_return_address(0))){SetLastError(ERROR_ACCESS_DENIED);return NULL;}
    void *prev=exec_guard_tls!=TLS_OUT_OF_INDEXES?TlsGetValue(exec_guard_tls):NULL;
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES&&!prev)TlsSetValue(exec_guard_tls,(void *)1);
    LPVOID res=original_map_view_ex(mapping,access,off_hi,off_lo,bytes,base);
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES&&!prev)TlsSetValue(exec_guard_tls,NULL);
    return res;
}
static HANDLE WINAPI guard_heap_create(DWORD options,SIZE_T initial,SIZE_T maximum) {
    if((options&HEAP_CREATE_ENABLE_EXECUTE)&&!(release_flags&TRANSCEN_WEAK_DLL)&&deny_exec_memory_op("HeapCreate",NULL,maximum?maximum:initial,PAGE_EXECUTE_READWRITE,__builtin_return_address(0))){SetLastError(ERROR_ACCESS_DENIED);return NULL;}
    void *prev=exec_guard_tls!=TLS_OUT_OF_INDEXES?TlsGetValue(exec_guard_tls):NULL;
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES&&!prev)TlsSetValue(exec_guard_tls,(void *)1);
    HANDLE res=original_heap_create(options,initial,maximum);
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES&&!prev)TlsSetValue(exec_guard_tls,NULL);
    return res;
}
static int is_sensitive_symbol_name(HMODULE module,const char *name) {
    if(!name||!name[0])return 0;
    if(module==code_jvm){
        if(name[0]=='g'&&strncmp(name,"gHotSpotVM",10)==0)return 2;
        if(name[0]=='J'&&(strncmp(name,"JVM_DefineClass",15)==0||strcmp(name,"JVM_LookupDefineClass")==0
                ||strcmp(name,"JNI_GetCreatedJavaVMs")==0))return 1;
        return 0;
    }
    if(module==code_ntdll){
        if(name[0]=='N'||name[0]=='Z'){
            const char *s=name+2;
            if(strcmp(s,"AllocateVirtualMemory")==0||strcmp(s,"AllocateVirtualMemoryEx")==0
                    ||strcmp(s,"ProtectVirtualMemory")==0||strcmp(s,"WriteVirtualMemory")==0
                    ||strcmp(s,"CreateSection")==0||strcmp(s,"CreateSectionEx")==0
                    ||strcmp(s,"OpenSection")==0
                    ||strcmp(s,"MapViewOfSection")==0||strcmp(s,"MapViewOfSectionEx")==0
                    ||strcmp(s,"CreateThreadEx")==0||strcmp(s,"CreateThread")==0
                    ||strcmp(s,"QueueApcThread")==0||strcmp(s,"QueueApcThreadEx")==0
                    ||strcmp(s,"SetContextThread")==0||strcmp(s,"Continue")==0||strcmp(s,"ContinueEx")==0
                    ||strcmp(s,"SuspendThread")==0||strcmp(s,"TerminateThread")==0
                    ||strcmp(s,"SuspendProcess")==0||strcmp(s,"TerminateProcess")==0
                    ||strcmp(s,"SetInformationProcess")==0)return 1;
        }else if(name[0]=='L'&&(strcmp(name,"LdrLoadDll")==0||strncmp(name,"LdrGetProcedureAddress",22)==0)){
            return 1;
        }else if(name[0]=='R'&&(strcmp(name,"RtlCreateHeap")==0||strcmp(name,"RtlCreateUserThread")==0
                ||strncmp(name,"RtlAddVectored",14)==0||strcmp(name,"RtlQueueWorkItem")==0)){
            return 1;
        }else if(name[0]=='T'&&(strcmp(name,"TpAllocWork")==0||strcmp(name,"TpAllocTimer")==0
                ||strcmp(name,"TpAllocWait")==0)){
            return 1;
        }
        return 0;
    }
    if(module==code_kernel||module==code_base){
        if(name[0]=='V'&&(strncmp(name,"VirtualAlloc",12)==0||strncmp(name,"VirtualProtect",14)==0))return 1;
        if(name[0]=='L'&&strncmp(name,"LoadLibrary",11)==0)return 1;
        if(name[0]=='C'&&(strcmp(name,"CreateThread")==0||strcmp(name,"CreateRemoteThread")==0))return 1;
        if(name[0]=='H'&&strcmp(name,"HeapCreate")==0)return 1;
        if(name[0]=='M'&&strncmp(name,"MapViewOfFile",13)==0)return 1;
    }
    return 0;
}
static int deny_symbol_resolution(HMODULE module,const char *proc_name,void *direct_caller,const char *entry) {
    if((release_flags&TRANSCEN_WEAK_DLL)||!code_owner||!proc_name)return 0;
    if(proc_guard_tls!=TLS_OUT_OF_INDEXES&&TlsGetValue(proc_guard_tls)!=NULL)return 0;
    int kind=is_sensitive_symbol_name(module,proc_name);
    if(!kind)return 0;
    if(proc_guard_tls!=TLS_OUT_OF_INDEXES)TlsSetValue(proc_guard_tls,(void *)1);
    void *real_caller=direct_caller;
    int is_img=0;
    int allowed=caller_stack_explicitly_allowed(direct_caller,kind==2?1:0,&real_caller,&is_img);
    if(proc_guard_tls!=TLS_OUT_OF_INDEXES)TlsSetValue(proc_guard_tls,NULL);
    if(allowed)return 0;
    note_denied_load();
    if(InterlockedIncrement(&proc_blocks)<=24){
        fprintf(stderr,"[reinforce2] Sensitive symbol resolution denied entry=%s symbol=%s caller=%p image=%d kind=%d\n",
                entry,proc_name,real_caller,is_img,kind);
        fflush(stderr);
    }
    return 1;
}
static FARPROC WINAPI guard_get_proc_address(HMODULE module,LPCSTR proc_name) {
    if(!(release_flags&TRANSCEN_WEAK_DLL)&&proc_name&&(((uintptr_t)proc_name)>>16)!=0
            &&(module==code_jvm||module==code_ntdll||module==code_kernel||module==code_base)
            &&deny_symbol_resolution(module,proc_name,__builtin_return_address(0),"GetProcAddress")){
        SetLastError(ERROR_ACCESS_DENIED);
        return NULL;
    }
    void *prev=proc_guard_tls!=TLS_OUT_OF_INDEXES?TlsGetValue(proc_guard_tls):NULL;
    if(proc_guard_tls!=TLS_OUT_OF_INDEXES&&!prev)TlsSetValue(proc_guard_tls,(void *)1);
    FARPROC res=original_get_proc_address(module,proc_name);
    if(proc_guard_tls!=TLS_OUT_OF_INDEXES&&!prev)TlsSetValue(proc_guard_tls,NULL);
    return res;
}
static int install_single_optional_hook(void *target, void *guard, void **orig, void **slot_out) {
    if (!target) return 0;
    if (MH_CreateHook(target, guard, orig) == MH_OK) {
        if (MH_EnableHook(target) == MH_OK) {
            if (slot_out) *slot_out = target;
            return 1;
        }
        MH_RemoveHook(target);
    }
    return 0;
}
static void remove_page_guards(void){
    for(size_t i=0;i<ARRAYSIZE(extra_page_hook_targets);i++)if(extra_page_hook_targets[i]){MH_RemoveHook(extra_page_hook_targets[i]);extra_page_hook_targets[i]=NULL;}
    for(size_t i=0;i<ARRAYSIZE(page_hook_targets);i++)if(page_hook_targets[i]){MH_RemoveHook(page_hook_targets[i]);page_hook_targets[i]=NULL;}
}
static MH_STATUS install_page_guards(HMODULE authority) {
    code_owner=authority;code_ntdll=GetModuleHandleW(L"ntdll.dll");code_kernel=GetModuleHandleW(L"kernel32.dll");
    code_base=GetModuleHandleW(L"kernelbase.dll");code_jvm=GetModuleHandleW(L"jvm.dll");
    HMODULE modules[]={code_kernel,code_kernel,code_ntdll,code_ntdll,code_kernel,code_kernel,code_ntdll};
    const char *names[]={"VirtualProtect","VirtualProtectEx","NtProtectVirtualMemory","NtWriteVirtualMemory","VirtualAlloc","VirtualAllocEx","NtAllocateVirtualMemory"};
    void *guards[]={(void *)guard_protect,(void *)guard_protect_ex,(void *)guard_nt_protect,(void *)guard_nt_write,(void *)guard_alloc,(void *)guard_alloc_ex,(void *)guard_nt_alloc};
    void **originals[]={(void **)&original_protect,(void **)&original_protect_ex,(void **)&original_nt_protect,(void **)&original_nt_write,(void **)&original_alloc,(void **)&original_alloc_ex,(void **)&original_nt_alloc};
    MH_STATUS status=MH_OK;
    for(size_t i=0;i<ARRAYSIZE(names);i++){
        void *target=modules[i]?(void *)GetProcAddress(modules[i],names[i]):NULL;
        if(!target){status=MH_ERROR_FUNCTION_NOT_FOUND;break;}
        status=MH_CreateHook(target,guards[i],originals[i]);if(status!=MH_OK)break;page_hook_targets[i]=target;
    }
    for(size_t i=0;status==MH_OK&&i<ARRAYSIZE(names);i++)status=MH_EnableHook(page_hook_targets[i]);
    if(status!=MH_OK){remove_page_guards();return status;}

    HMODULE kb = code_base ? code_base : code_kernel;
    int extra_ok = 0;
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES)TlsSetValue(exec_guard_tls,(void *)1);
    if(code_ntdll) extra_ok += install_single_optional_hook((void *)GetProcAddress(code_ntdll,"NtAllocateVirtualMemoryEx"),(void *)guard_nt_alloc_ex,(void **)&original_nt_alloc_ex,&extra_page_hook_targets[0]);
    if(code_ntdll) extra_ok += install_single_optional_hook((void *)GetProcAddress(code_ntdll,"NtMapViewOfSection"),(void *)guard_nt_map_view,(void **)&original_nt_map_view,&extra_page_hook_targets[1]);
    if(code_ntdll) extra_ok += install_single_optional_hook((void *)GetProcAddress(code_ntdll,"NtMapViewOfSectionEx"),(void *)guard_nt_map_view_ex,(void **)&original_nt_map_view_ex,&extra_page_hook_targets[2]);
    if(code_base)  extra_ok += install_single_optional_hook((void *)GetProcAddress(code_base,"VirtualAlloc2"),(void *)guard_virtual_alloc2,(void **)&original_virtual_alloc2,&extra_page_hook_targets[3]);
    if(code_base)  extra_ok += install_single_optional_hook((void *)GetProcAddress(code_base,"MapViewOfFileEx"),(void *)guard_map_view_ex,(void **)&original_map_view_ex,&extra_page_hook_targets[4]);
    if(kb)         extra_ok += install_single_optional_hook((void *)GetProcAddress(kb,"HeapCreate"),(void *)guard_heap_create,(void **)&original_heap_create,&extra_page_hook_targets[5]);
    if(kb)         extra_ok += install_single_optional_hook((void *)GetProcAddress(kb,"GetProcAddress"),(void *)guard_get_proc_address,(void **)&original_get_proc_address,&extra_page_hook_targets[6]);
    if(exec_guard_tls!=TLS_OUT_OF_INDEXES)TlsSetValue(exec_guard_tls,NULL);
    fprintf(stderr,"[reinforce2] Native image code/IAT write & executable-memory integrity ready (extended=%d)\n",extra_ok);
    return status;
}

typedef struct {jmethodID method;void *stub;} disabled_binding;
static disabled_binding *disabled_bindings;
static size_t disabled_count,disabled_capacity;
static SRWLOCK disabled_lock=SRWLOCK_INIT;
void reinforce2_enforce_disabled_binding(jmethodID method,void **replacement){
    AcquireSRWLockShared(&disabled_lock);
    for(size_t i=0;i<disabled_count;i++)if(disabled_bindings[i].method==method){*replacement=disabled_bindings[i].stub;break;}
    ReleaseSRWLockShared(&disabled_lock);
}
static int remember_disabled(jmethodID method,void *stub){
    int ok=1;AcquireSRWLockExclusive(&disabled_lock);
    for(size_t i=0;i<disabled_count;i++)if(disabled_bindings[i].method==method){disabled_bindings[i].stub=stub;ReleaseSRWLockExclusive(&disabled_lock);return 1;}
    if(disabled_count==disabled_capacity){size_t capacity=disabled_capacity?disabled_capacity*2:64;
        void *next=disabled_bindings?HeapReAlloc(GetProcessHeap(),0,disabled_bindings,capacity*sizeof(disabled_binding)):HeapAlloc(GetProcessHeap(),0,capacity*sizeof(disabled_binding));
        if(!next)ok=0;else{disabled_bindings=next;disabled_capacity=capacity;}}
    if(ok){disabled_bindings[disabled_count].method=method;disabled_bindings[disabled_count++].stub=stub;}
    ReleaseSRWLockExclusive(&disabled_lock);return ok;
}
static jlong JNICALL disabled_integer(JNIEnv *env, jobject owner, ...) {
    (void)env; (void)owner; note_denied_load();return 0;
}
static jfloat JNICALL disabled_float(JNIEnv *env, jobject owner, ...) {
    (void)env; (void)owner; note_denied_load();return 0.0f;
}
static jdouble JNICALL disabled_double(JNIEnv *env, jobject owner, ...) {
    (void)env; (void)owner; note_denied_load();return 0.0;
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
        if(!remember_disabled(methods[i],stub)){disabled=-1;break;}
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
    for(size_t i=0;i<additional_digest_count;i++)if(!memcmp(digest,additional_digests+i*SHA256_SIZE,SHA256_SIZE))return 2;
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

#define TRANSCEN_DLL_LOG_CONTEXT 1
static SRWLOCK dll_log_lock=SRWLOCK_INIT;
typedef struct {char *bytes;int length;DWORD error;} dll_log_text;
static dll_log_text dll_log_utf8(const wchar_t *text,size_t length){
    dll_log_text result={0};
    if(!text||length>32767){result.error=ERROR_INVALID_DATA;return result;}
    if(!length)return result;
    int size=WideCharToMultiByte(CP_UTF8,WC_ERR_INVALID_CHARS,text,(int)length,NULL,0,NULL,NULL);
    if(!size){result.error=GetLastError();return result;}
    result.bytes=HeapAlloc(GetProcessHeap(),0,(size_t)size);
    if(!result.bytes){result.error=ERROR_NOT_ENOUGH_MEMORY;return result;}
    result.length=WideCharToMultiByte(CP_UTF8,WC_ERR_INVALID_CHARS,text,(int)length,result.bytes,size,NULL,NULL);
    if(!result.length){result.error=GetLastError();HeapFree(GetProcessHeap(),0,result.bytes);result.bytes=NULL;}
    return result;
}
static void dll_log_quoted(const dll_log_text *text,const char *unavailable){
    fputc('"',stderr);
    if(text->error)fputs(unavailable,stderr);
    else for(int i=0;i<text->length;i++){
        unsigned char value=(unsigned char)text->bytes[i];
        if(value=='"'||value=='\\'){fputc('\\',stderr);fputc(value,stderr);}
        else if(value<32||value==127)fprintf(stderr,"\\u%04X",value);
        else fputc(value,stderr);
    }
    fputc('"',stderr);
}

static void log_dll_rejection(const char *reason,const char *entry,
        const unsigned char *digest,HANDLE file,const UNICODE_STRING *requested,DWORD operation_error){
    DWORD saved_error=GetLastError(),path_error=0;
    wchar_t *path=NULL;DWORD path_length=0;
    if(file&&file!=INVALID_HANDLE_VALUE){
        DWORD capacity=GetFinalPathNameByHandleW(file,NULL,0,FILE_NAME_OPENED|VOLUME_NAME_DOS);
        if(!capacity)path_error=GetLastError();
        else if(capacity>32768)path_error=ERROR_FILENAME_EXCED_RANGE;
        else {
            path=HeapAlloc(GetProcessHeap(),0,((size_t)capacity+1)*sizeof(wchar_t));
            if(!path)path_error=ERROR_NOT_ENOUGH_MEMORY;
            else {
                path_length=GetFinalPathNameByHandleW(file,path,capacity+1,FILE_NAME_OPENED|VOLUME_NAME_DOS);
                if(!path_length)path_error=GetLastError();
                else if(path_length>capacity){path_error=ERROR_INSUFFICIENT_BUFFER;path_length=0;}
            }
        }
    }else path_error=ERROR_INVALID_HANDLE;
    dll_log_text actual={0},request={0},name={0};
    if(path_length&&!path_error)actual=dll_log_utf8(path,path_length);
    else actual.error=path_error?path_error:ERROR_NOT_FOUND;
    if(requested&&requested->Buffer&&requested->Length%sizeof(wchar_t)==0)
        request=dll_log_utf8(requested->Buffer,requested->Length/sizeof(wchar_t));
    else request.error=requested?ERROR_INVALID_DATA:ERROR_NOT_FOUND;
    const wchar_t *name_source=NULL;size_t name_length=0;
    if(path_length&&!path_error){name_source=path;name_length=path_length;}
    else if(requested&&requested->Buffer&&!request.error){name_source=requested->Buffer;name_length=requested->Length/sizeof(wchar_t);}
    if(name_source){
        size_t start=name_length;
        while(start&&name_source[start-1]!=L'\\'&&name_source[start-1]!=L'/')start--;
        name=dll_log_utf8(name_source+start,name_length-start);
    }else name.error=ERROR_NOT_FOUND;
    char hex[SHA256_SIZE*2+1];
    if(digest){
        for(size_t i=0;i<SHA256_SIZE;i++){hex[2*i]="0123456789ABCDEF"[digest[i]>>4];hex[2*i+1]="0123456789ABCDEF"[digest[i]&15];}
        hex[sizeof(hex)-1]=0;
    }
    AcquireSRWLockExclusive(&dll_log_lock);
    fprintf(stderr,"[reinforce2] DLL image rejected: reason=%s entry=%s digest=%s name=",reason,entry,digest?hex:"<unavailable>");
    dll_log_quoted(&name,"<unavailable>");fputs(" path=",stderr);
    dll_log_quoted(&actual,file&&file!=INVALID_HANDLE_VALUE?"<unavailable>":"<no-file-handle>");
    fputs(" requested=",stderr);dll_log_quoted(&request,"<not-available>");
    fprintf(stderr," operation_win32=%lu path_query_error=%lu path_error=%lu requested_error=%lu name_error=%lu pid=%lu tid=%lu\n",
            operation_error,path_error,actual.error,request.error,name.error,GetCurrentProcessId(),GetCurrentThreadId());
    fflush(stderr);ReleaseSRWLockExclusive(&dll_log_lock);
    if(actual.bytes)HeapFree(GetProcessHeap(),0,actual.bytes);
    if(request.bytes)HeapFree(GetProcessHeap(),0,request.bytes);
    if(name.bytes)HeapFree(GetProcessHeap(),0,name.bytes);
    if(path)HeapFree(GetProcessHeap(),0,path);
    SetLastError(saved_error);
}
static int deny_digest(const unsigned char digest[SHA256_SIZE], const char *entry,
        HANDLE file,const UNICODE_STRING *requested) {
    if (!allow_digest(digest)) {
        log_dll_rejection("not-in-allowlist",entry,digest,file,requested,0);
        return 1;
    }
    return 0;
}

typedef LONG (WINAPI *trs_win_verify_trust_fn)(HWND, GUID *, LPVOID);
typedef BOOL (WINAPI *trs_cat_acq2_fn)(HCATADMIN *, const GUID *, PCWSTR, PCCERT_STRONG_SIGN_PARA, DWORD);
typedef BOOL (WINAPI *trs_cat_acq_fn)(HCATADMIN *, const GUID *, DWORD);
typedef BOOL (WINAPI *trs_cat_hash2_fn)(HCATADMIN, HANDLE, DWORD *, BYTE *, DWORD);
typedef BOOL (WINAPI *trs_cat_hash_fn)(HANDLE, DWORD *, BYTE *, DWORD);
typedef HCATINFO (WINAPI *trs_cat_enum_fn)(HCATADMIN, BYTE *, DWORD, DWORD, HCATINFO *);
typedef BOOL (WINAPI *trs_cat_info_fn)(HCATINFO, CATALOG_INFO *, DWORD);
typedef BOOL (WINAPI *trs_cat_rel_info_fn)(HCATADMIN, HCATINFO, DWORD);
typedef BOOL (WINAPI *trs_cat_rel_ctx_fn)(HCATADMIN, DWORD);

static HMODULE auto_wintrust_mod;
static trs_win_verify_trust_fn p_win_verify_trust;
static trs_cat_acq2_fn p_cat_acquire2;
static trs_cat_acq_fn p_cat_acquire;
static trs_cat_hash2_fn p_cat_hash2;
static trs_cat_hash_fn p_cat_hash;
static trs_cat_enum_fn p_cat_enum;
static trs_cat_info_fn p_cat_info;
static trs_cat_rel_info_fn p_cat_rel_info;
static trs_cat_rel_ctx_fn p_cat_rel_ctx;

static wchar_t auto_prefixes[8][512];
static size_t auto_prefix_lengths[8];
static size_t auto_prefix_count;
static SRWLOCK auto_digest_lock = SRWLOCK_INIT;
static unsigned char *auto_digests;
static size_t auto_digest_count, auto_digest_cap;
static volatile LONG auto_trust_logs;

static size_t canonicalize_dos_path(const wchar_t *input, size_t length, wchar_t *out, size_t cap);
static int has_trusted_system_or_jdk_path(const wchar_t *canon, size_t clen);
static int allowed_thread_entry(void *entry);

static void add_auto_prefix(const wchar_t *dir) {
    if (!dir || !dir[0] || auto_prefix_count >= ARRAYSIZE(auto_prefixes)) return;
    wchar_t *canon = HeapAlloc(GetProcessHeap(), 0, 32768 * sizeof(wchar_t));
    if (!canon) return;
    size_t len = canonicalize_dos_path(dir, wcslen(dir), canon, 32768);
    if (len > 0 && len + 2 < ARRAYSIZE(auto_prefixes[0])) {
        if (canon[len - 1] != L'\\' && canon[len - 1] != L'/') canon[len++] = L'\\';
        canon[len] = L'\0';
        for (size_t i = 0; i < auto_prefix_count; i++) {
            if (auto_prefix_lengths[i] == len &&
                    CompareStringOrdinal(auto_prefixes[i], (int)len, canon, (int)len, TRUE) == CSTR_EQUAL) {
                HeapFree(GetProcessHeap(), 0, canon);
                return;
            }
        }
        memcpy(auto_prefixes[auto_prefix_count], canon, (len + 1) * sizeof(wchar_t));
        auto_prefix_lengths[auto_prefix_count] = len;
        auto_prefix_count++;
    }
    HeapFree(GetProcessHeap(), 0, canon);
}

static int auto_digest_cached(const unsigned char digest[SHA256_SIZE]) {
    int found = 0;
    AcquireSRWLockShared(&auto_digest_lock);
    for (size_t i = 0; i < auto_digest_count; i++) {
        if (memcmp(auto_digests + i * SHA256_SIZE, digest, SHA256_SIZE) == 0) {
            found = 1;
            break;
        }
    }
    ReleaseSRWLockShared(&auto_digest_lock);
    return found;
}

static void remember_auto_digest(const unsigned char digest[SHA256_SIZE]) {
    AcquireSRWLockExclusive(&auto_digest_lock);
    for (size_t i = 0; i < auto_digest_count; i++) {
        if (memcmp(auto_digests + i * SHA256_SIZE, digest, SHA256_SIZE) == 0) {
            ReleaseSRWLockExclusive(&auto_digest_lock);
            return;
        }
    }
    if (auto_digest_count == auto_digest_cap) {
        size_t next_cap = auto_digest_cap ? auto_digest_cap * 2 : 128;
        if (next_cap <= 8192) {
            unsigned char *next = auto_digests
                    ? HeapReAlloc(GetProcessHeap(), 0, auto_digests, next_cap * SHA256_SIZE)
                    : HeapAlloc(GetProcessHeap(), 0, next_cap * SHA256_SIZE);
            if (next) {
                auto_digests = next;
                auto_digest_cap = next_cap;
            }
        }
    }
    if (auto_digest_count < auto_digest_cap) {
        memcpy(auto_digests + auto_digest_count * SHA256_SIZE, digest, SHA256_SIZE);
        auto_digest_count++;
    }
    ReleaseSRWLockExclusive(&auto_digest_lock);
}

static wchar_t *query_final_dos_path(HANDLE file, size_t *out_len) {
    if (out_len) *out_len = 0;
    if (!file || file == INVALID_HANDLE_VALUE) return NULL;
    DWORD cap = GetFinalPathNameByHandleW(file, NULL, 0, FILE_NAME_NORMALIZED | VOLUME_NAME_DOS);
    DWORD flags = FILE_NAME_NORMALIZED | VOLUME_NAME_DOS;
    if (!cap) {
        flags = FILE_NAME_OPENED | VOLUME_NAME_DOS;
        cap = GetFinalPathNameByHandleW(file, NULL, 0, flags);
    }
    if (!cap || cap >= 32760) return NULL;
    wchar_t *raw = HeapAlloc(GetProcessHeap(), 0, (cap + 4) * sizeof(wchar_t));
    if (!raw) return NULL;
    DWORD len = GetFinalPathNameByHandleW(file, raw, cap + 2, flags);
    if (!len || len > cap + 1) {
        HeapFree(GetProcessHeap(), 0, raw);
        return NULL;
    }
    wchar_t *canon = HeapAlloc(GetProcessHeap(), 0, 32768 * sizeof(wchar_t));
    if (!canon) {
        HeapFree(GetProcessHeap(), 0, raw);
        return NULL;
    }
    size_t clen = canonicalize_dos_path(raw, len, canon, 32768);
    HeapFree(GetProcessHeap(), 0, raw);
    if (!clen) {
        HeapFree(GetProcessHeap(), 0, canon);
        return NULL;
    }
    if (out_len) *out_len = clen;
    return canon;
}

static int has_trusted_system_or_jdk_path(const wchar_t *canon, size_t clen) {
    if (!canon || !clen) return 0;
    DWORD attrs = GetFileAttributesW(canon);
    if (attrs == INVALID_FILE_ATTRIBUTES || (attrs & (FILE_ATTRIBUTE_DIRECTORY | FILE_ATTRIBUTE_REPARSE_POINT))) {
        return 0;
    }
    for (size_t i = 0; i < auto_prefix_count; i++) {
        size_t plen = auto_prefix_lengths[i];
        if (clen > plen && CompareStringOrdinal(canon, (int)plen, auto_prefixes[i], (int)plen, TRUE) == CSTR_EQUAL) {
            return 1;
        }
    }
    return 0;
}

static const char *verify_file_authenticode(HANDLE file, const wchar_t *canon_path) {
    if (!p_win_verify_trust || !file || file == INVALID_HANDLE_VALUE || !canon_path) return NULL;
    if (auto_trust_tls != TLS_OUT_OF_INDEXES && TlsGetValue(auto_trust_tls) != NULL) return NULL;
    if (auto_trust_tls != TLS_OUT_OF_INDEXES) TlsSetValue(auto_trust_tls, (void *)1);

    LARGE_INTEGER zero;
    zero.QuadPart = 0;
    SetFilePointerEx(file, zero, NULL, FILE_BEGIN);

    const char *verified = NULL;
    GUID action = WINTRUST_ACTION_GENERIC_VERIFY_V2;
    WINTRUST_FILE_INFO fi;
    memset(&fi, 0, sizeof(fi));
    fi.cbStruct = sizeof(fi);
    fi.pcwszFilePath = canon_path;
    fi.hFile = file;

    WINTRUST_DATA wtd;
    memset(&wtd, 0, sizeof(wtd));
    wtd.cbStruct = sizeof(wtd);
    wtd.dwUIChoice = WTD_UI_NONE;
    wtd.fdwRevocationChecks = WTD_REVOKE_NONE;
    wtd.dwUnionChoice = WTD_CHOICE_FILE;
    wtd.pFile = &fi;
    wtd.dwStateAction = WTD_STATEACTION_VERIFY;
    wtd.dwProvFlags = WTD_REVOCATION_CHECK_NONE | WTD_CACHE_ONLY_URL_RETRIEVAL;

    LONG st = p_win_verify_trust((HWND)INVALID_HANDLE_VALUE, &action, &wtd);
    wtd.dwStateAction = WTD_STATEACTION_CLOSE;
    p_win_verify_trust((HWND)INVALID_HANDLE_VALUE, &action, &wtd);
    if (st == ERROR_SUCCESS) {
        verified = "authenticode-signed";
    } else if (p_cat_enum && p_cat_info && p_cat_rel_info && p_cat_rel_ctx) {
        HCATADMIN admin = NULL;
        BOOL acq = (p_cat_acquire2 && p_cat_acquire2(&admin, NULL, L"SHA256", NULL, 0)) ||
                (p_cat_acquire && p_cat_acquire(&admin, NULL, 0));
        if (acq && admin) {
            BYTE hash[64];
            DWORD hlen = sizeof(hash);
            SetFilePointerEx(file, zero, NULL, FILE_BEGIN);
            BOOL hashed = (p_cat_hash2 && p_cat_hash2(admin, file, &hlen, hash, 0)) ||
                    (p_cat_hash && p_cat_hash(file, &hlen, hash, 0));
            if (hashed && hlen > 0 && hlen <= 64) {
                HCATINFO cat = p_cat_enum(admin, hash, hlen, 0, NULL);
                if (cat) {
                    CATALOG_INFO ci;
                    memset(&ci, 0, sizeof(ci));
                    ci.cbStruct = sizeof(ci);
                    if (p_cat_info(cat, &ci, 0)) {
                        wchar_t tag[130];
                        for (DWORD i = 0; i < hlen; i++) {
                            swprintf(tag + i * 2, 3, L"%02X", hash[i]);
                        }
                        WINTRUST_CATALOG_INFO wci;
                        memset(&wci, 0, sizeof(wci));
                        wci.cbStruct = sizeof(wci);
                        wci.pcwszCatalogFilePath = ci.wszCatalogFile;
                        wci.pcwszMemberFilePath = canon_path;
                        wci.hMemberFile = file;
                        wci.pbCalculatedFileHash = hash;
                        wci.cbCalculatedFileHash = hlen;
                        wci.pcwszMemberTag = tag;
                        memset(&wtd, 0, sizeof(wtd));
                        wtd.cbStruct = sizeof(wtd);
                        wtd.dwUIChoice = WTD_UI_NONE;
                        wtd.fdwRevocationChecks = WTD_REVOKE_NONE;
                        wtd.dwUnionChoice = WTD_CHOICE_CATALOG;
                        wtd.pCatalog = &wci;
                        wtd.dwStateAction = WTD_STATEACTION_VERIFY;
                        wtd.dwProvFlags = WTD_REVOCATION_CHECK_NONE | WTD_CACHE_ONLY_URL_RETRIEVAL;
                        SetFilePointerEx(file, zero, NULL, FILE_BEGIN);
                        st = p_win_verify_trust((HWND)INVALID_HANDLE_VALUE, &action, &wtd);
                        wtd.dwStateAction = WTD_STATEACTION_CLOSE;
                        p_win_verify_trust((HWND)INVALID_HANDLE_VALUE, &action, &wtd);
                        if (st == ERROR_SUCCESS) verified = "catalog-signed";
                    }
                    p_cat_rel_info(admin, cat, 0);
                }
            }
            p_cat_rel_ctx(admin, 0);
        }
    }
    if (auto_trust_tls != TLS_OUT_OF_INDEXES) TlsSetValue(auto_trust_tls, NULL);
    return verified;
}

static void init_auto_trust(void) {
    wchar_t *buf = (wchar_t *)HeapAlloc(GetProcessHeap(), 0, 32768 * sizeof(wchar_t));
    wchar_t *sub = (wchar_t *)HeapAlloc(GetProcessHeap(), 0, 32768 * sizeof(wchar_t));
    if (buf && sub) {
        DWORD n = GetSystemDirectoryW(buf, 32768);
        if (n > 0 && n < 32768) add_auto_prefix(buf);

        n = GetWindowsDirectoryW(buf, 32768);
        if (n > 0 && n + 32 < 32768) {
            if (buf[n - 1] == L'\\') buf[--n] = L'\0';
            if (swprintf(sub, 32768, L"%ls\\SysWOW64", buf) > 0) add_auto_prefix(sub);
            if (swprintf(sub, 32768, L"%ls\\WinSxS", buf) > 0) add_auto_prefix(sub);
            if (swprintf(sub, 32768, L"%ls\\SystemApps", buf) > 0) add_auto_prefix(sub);
        }

        n = GetModuleFileNameW(NULL, buf, 32768);
        if (n > 0 && n < 32768) {
            size_t end = n;
            while (end > 0 && buf[end - 1] != L'\\' && buf[end - 1] != L'/') end--;
            if (end > 0) {
                buf[end] = L'\0';
                add_auto_prefix(buf);
                if (end > 4) {
                    size_t dir_end = end - 1;
                    while (dir_end > 0 && buf[dir_end - 1] != L'\\' && buf[dir_end - 1] != L'/') dir_end--;
                    if (CompareStringOrdinal(buf + dir_end, (int)(end - 1 - dir_end), L"bin", 3, TRUE) == CSTR_EQUAL ||
                            CompareStringOrdinal(buf + dir_end, (int)(end - 1 - dir_end), L"jre", 3, TRUE) == CSTR_EQUAL) {
                        buf[dir_end] = L'\0';
                        if (swprintf(sub, 32768, L"%lsbin", buf) > 0) add_auto_prefix(sub);
                        if (swprintf(sub, 32768, L"%lslib", buf) > 0) add_auto_prefix(sub);
                        if (swprintf(sub, 32768, L"%lsjre\\bin", buf) > 0) add_auto_prefix(sub);
                    }
                }
            }
        }
    }
    if (sub) HeapFree(GetProcessHeap(), 0, sub);
    if (buf) HeapFree(GetProcessHeap(), 0, buf);

    if (!(release_flags & TRANSCEN_AUTO_DLL_WHITELIST)) return;

    auto_wintrust_mod = LoadLibraryW(L"wintrust.dll");
    if (auto_wintrust_mod) {
        p_win_verify_trust = (trs_win_verify_trust_fn)(void *)GetProcAddress(auto_wintrust_mod, "WinVerifyTrust");
        p_cat_acquire2 = (trs_cat_acq2_fn)(void *)GetProcAddress(auto_wintrust_mod, "CryptCATAdminAcquireContext2");
        p_cat_acquire = (trs_cat_acq_fn)(void *)GetProcAddress(auto_wintrust_mod, "CryptCATAdminAcquireContext");
        p_cat_hash2 = (trs_cat_hash2_fn)(void *)GetProcAddress(auto_wintrust_mod, "CryptCATAdminCalcHashFromFileHandle2");
        p_cat_hash = (trs_cat_hash_fn)(void *)GetProcAddress(auto_wintrust_mod, "CryptCATAdminCalcHashFromFileHandle");
        p_cat_enum = (trs_cat_enum_fn)(void *)GetProcAddress(auto_wintrust_mod, "CryptCATAdminEnumCatalogFromHash");
        p_cat_info = (trs_cat_info_fn)(void *)GetProcAddress(auto_wintrust_mod, "CryptCATCatalogInfoFromContext");
        p_cat_rel_info = (trs_cat_rel_info_fn)(void *)GetProcAddress(auto_wintrust_mod, "CryptCATAdminReleaseCatalogContext");
        p_cat_rel_ctx = (trs_cat_rel_ctx_fn)(void *)GetProcAddress(auto_wintrust_mod, "CryptCATAdminReleaseContext");
    }
}

static int allow_exact_path(const wchar_t *canon, size_t clen) {
    if (!canon || !clen) return 0;
    DWORD attrs = GetFileAttributesW(canon);
    if (attrs == INVALID_FILE_ATTRIBUTES || (attrs & (FILE_ATTRIBUTE_DIRECTORY | FILE_ATTRIBUTE_REPARSE_POINT))) {
        return 0;
    }
    for (size_t i = 0; i < ARRAYSIZE(allowed_image_paths); i++) {
        const wchar_t *entry = allowed_image_paths[i];
        size_t elen = wcslen(entry);
        if (elen == clen && CompareStringOrdinal(canon, (int)clen, entry, (int)clen, TRUE) == CSTR_EQUAL) {
            return 1;
        }
    }
    for (size_t i = 0; i < additional_path_count; i++) {
        if (additional_path_lengths[i] == clen &&
                CompareStringOrdinal(canon, (int)clen, additional_paths[i], (int)clen, TRUE) == CSTR_EQUAL) {
            return 2;
        }
    }
    return 0;
}

static int allow_file_image(HANDLE file, const unsigned char digest[SHA256_SIZE],
        const char *entry) {
    int digest_match = allow_digest(digest);
    if (digest_match == 1) return 1;
    if (digest_match == 2) {
        if (!auto_digest_cached(digest)) {
            remember_auto_digest(digest);
            if (InterlockedIncrement(&auto_trust_logs) <= 64) {
                size_t clen = 0;
                wchar_t *canon = query_final_dos_path(file, &clen);
                fprintf(stderr, "[transcen-config] Whitelisted DLL via config SHA-256 entry=%s path=\"%ls\"\n",
                        entry ? entry : "?", canon ? canon : L"<unavailable>");
                if (canon) HeapFree(GetProcessHeap(), 0, canon);
            }
        }
        return 1;
    }
    if (auto_digest_cached(digest)) return 1;

    size_t clen = 0;
    wchar_t *canon = query_final_dos_path(file, &clen);
    if (!canon) return 0;

    int path_match = allow_exact_path(canon, clen);
    if (path_match) {
        remember_auto_digest(digest);
        if (path_match == 2 && InterlockedIncrement(&auto_trust_logs) <= 64) {
            fprintf(stderr, "[transcen-config] Whitelisted DLL via config path allowlist entry=%s path=\"%ls\"\n",
                    entry ? entry : "?", canon);
        }
        HeapFree(GetProcessHeap(), 0, canon);
        return 1;
    }

    if (!(release_flags & TRANSCEN_AUTO_DLL_WHITELIST)) {
        HeapFree(GetProcessHeap(), 0, canon);
        return 0;
    }

    const char *reason = NULL;
    if (has_trusted_system_or_jdk_path(canon, clen)) {
        reason = "trusted-path";
    } else {
        reason = verify_file_authenticode(file, canon);
    }

    if (reason) {
        remember_auto_digest(digest);
        if (InterlockedIncrement(&auto_trust_logs) <= 64) {
            fprintf(stderr, "[transcen-config] Auto-whitelisted DLL via %s entry=%s path=\"%ls\"\n",
                    reason, entry ? entry : "?", canon);
        }
        HeapFree(GetProcessHeap(), 0, canon);
        return 1;
    }
    HeapFree(GetProcessHeap(), 0, canon);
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

typedef struct {
    DWORD vol;
    DWORD idx_hi;
    DWORD idx_lo;
    DWORD size_hi;
    DWORD size_lo;
    DWORD mtime_hi;
    DWORD mtime_lo;
} cached_file_id;

static SRWLOCK auto_file_id_lock = SRWLOCK_INIT;
static cached_file_id auto_file_ids[128];
static size_t auto_file_id_count;

static int read_file_id(HANDLE file, cached_file_id *out) {
    BY_HANDLE_FILE_INFORMATION info;
    if (!file || file == INVALID_HANDLE_VALUE || !GetFileInformationByHandle(file, &info)) return 0;
    if (info.dwFileAttributes & (FILE_ATTRIBUTE_DIRECTORY | FILE_ATTRIBUTE_REPARSE_POINT)) return 0;
    out->vol = info.dwVolumeSerialNumber;
    out->idx_hi = info.nFileIndexHigh;
    out->idx_lo = info.nFileIndexLow;
    out->size_hi = info.nFileSizeHigh;
    out->size_lo = info.nFileSizeLow;
    out->mtime_hi = info.ftLastWriteTime.dwHighDateTime;
    out->mtime_lo = info.ftLastWriteTime.dwLowDateTime;
    return 1;
}

static int auto_file_id_cached(HANDLE file) {
    cached_file_id id;
    if (!read_file_id(file, &id)) return 0;
    int found = 0;
    AcquireSRWLockShared(&auto_file_id_lock);
    for (size_t i = 0; i < auto_file_id_count; i++) {
        if (memcmp(&auto_file_ids[i], &id, sizeof(id)) == 0) {
            found = 1;
            break;
        }
    }
    ReleaseSRWLockShared(&auto_file_id_lock);
    return found;
}

static void remember_auto_file_id(HANDLE file) {
    cached_file_id id;
    if (!read_file_id(file, &id)) return;
    AcquireSRWLockExclusive(&auto_file_id_lock);
    for (size_t i = 0; i < auto_file_id_count; i++) {
        if (memcmp(&auto_file_ids[i], &id, sizeof(id)) == 0) {
            ReleaseSRWLockExclusive(&auto_file_id_lock);
            return;
        }
    }
    if (auto_file_id_count < ARRAYSIZE(auto_file_ids)) {
        auto_file_ids[auto_file_id_count++] = id;
    }
    ReleaseSRWLockExclusive(&auto_file_id_lock);
}

static int allow_file_path_fast(HANDLE file, const char *entry) {
    size_t clen = 0;
    wchar_t *canon = query_final_dos_path(file, &clen);
    if (!canon) return 0;
    int path_match = allow_exact_path(canon, clen);
    if (path_match) {
        remember_auto_file_id(file);
        if (path_match == 2 && InterlockedIncrement(&auto_trust_logs) <= 64) {
            fprintf(stderr, "[transcen-config] Whitelisted DLL via config path allowlist entry=%s path=\"%ls\"\n",
                    entry ? entry : "?", canon);
        }
        HeapFree(GetProcessHeap(), 0, canon);
        return 1;
    }
    if ((release_flags & TRANSCEN_AUTO_DLL_WHITELIST) && has_trusted_system_or_jdk_path(canon, clen)) {
        remember_auto_file_id(file);
        if (InterlockedIncrement(&auto_trust_logs) <= 64) {
            fprintf(stderr, "[transcen-config] Auto-whitelisted DLL via trusted-path entry=%s path=\"%ls\"\n",
                    entry ? entry : "?", canon);
        }
        HeapFree(GetProcessHeap(), 0, canon);
        return 1;
    }
    HeapFree(GetProcessHeap(), 0, canon);
    return 0;
}

static int deny_image(HANDLE file, const char *entry,const UNICODE_STRING *requested) {
    if (auto_file_id_cached(file)) return 0;
    if (allow_file_path_fast(file, entry)) return 0;
    unsigned char digest[SHA256_SIZE];
    if (hash_file(file, digest)) {
        if (allow_file_image(file, digest, entry)) {
            remember_auto_file_id(file);
            return 0;
        }
        log_dll_rejection("not-in-allowlist", entry, digest, file, requested, 0);
        return 1;
    }
    log_dll_rejection("image-hash-unavailable",entry,NULL,file,requested,GetLastError());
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
    if (code_owner && module == code_owner) { FreeLibrary(module); return 1; }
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
    if (file != INVALID_HANDLE_VALUE) {
        if (auto_file_id_cached(file) || allow_file_path_fast(file, "NtCreateThreadEx")) {
            allowed = 1;
        } else if (hash_file(file, digest) && allow_file_image(file, digest, "NtCreateThreadEx")) {
            remember_auto_file_id(file);
            allowed = 1;
        }
    }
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

static DWORD WINAPI neutralized_thread_noop(LPVOID unused) {
    (void)unused;
    return 0;
}

static int is_thread_launch_thunk_module(void *mod_base) {
    if (!mod_base) return 0;
    if (mod_base == code_ntdll || mod_base == code_kernel || mod_base == code_base) return 1;
    static HMODULE cached_ucrt = NULL, cached_msvcrt = NULL;
    static volatile LONG crt_checked = 0;
    if (!InterlockedCompareExchange(&crt_checked, 0, 0)) {
        cached_ucrt = GetModuleHandleW(L"ucrtbase.dll");
        cached_msvcrt = GetModuleHandleW(L"msvcrt.dll");
        InterlockedExchange(&crt_checked, 1);
    }
    return (cached_ucrt && mod_base == (void *)cached_ucrt)
        || (cached_msvcrt && mod_base == (void *)cached_msvcrt);
}

static PVOID find_disallowed_thread_caller(void) {
    PVOID frames[24];
    USHORT count = RtlCaptureStackBackTrace(1, ARRAYSIZE(frames), frames, NULL);
    int left_guard_wrapper = 0;
    for (USHORT i = 0; i < count; i++) {
        PVOID frame = frames[i];
        MEMORY_BASIC_INFORMATION region;
        if (!frame || !VirtualQuery(frame, &region, sizeof(region))) continue;
        if (region.Type == MEM_IMAGE) {
            if (region.AllocationBase == code_owner) {
                if (!left_guard_wrapper) continue;
                return NULL;
            }
            left_guard_wrapper = 1;
            if (region.AllocationBase == code_jvm) return NULL;
            if (is_thread_launch_thunk_module(region.AllocationBase)) continue;

            return allowed_thread_entry(frame) ? NULL : frame;
        }

        return frame;
    }
    return NULL;
}

typedef NTSTATUS (NTAPI *queue_apc_fn)(HANDLE, PVOID, PVOID, PVOID, PVOID);
typedef NTSTATUS (NTAPI *query_info_thread_fn)(HANDLE, ULONG, PVOID, ULONG, PULONG);
static queue_apc_fn original_queue_apc;
static query_info_thread_fn p_nt_query_info_thread;
static void *apc_hook;
static volatile LONG apc_blocks;
static volatile LONG patrol_suspends;
static ULONGLONG last_thread_patrol_ms;
static SRWLOCK patrol_tid_lock = SRWLOCK_INIT;
static DWORD patrol_known_tids[512];
static size_t patrol_known_count;

static NTSTATUS NTAPI guard_queue_apc(HANDLE thread, PVOID apc_routine, PVOID arg1, PVOID arg2, PVOID arg3) {
    if (!(release_flags & TRANSCEN_ALLOW_THREADS) && apc_routine) {
        PVOID rejected = !allowed_thread_entry(apc_routine) ? apc_routine : find_disallowed_thread_caller();
        if (rejected) {
            note_denied_load();
            if (InterlockedIncrement(&apc_blocks) <= 24) {
                fprintf(stderr, "[reinforce2] Untrusted native APC denied target=%p rejected=%p\n",
                        apc_routine, rejected);
                fflush(stderr);
            }
            return DLL_ACCESS_DENIED;
        }
    }
    return original_queue_apc(thread, apc_routine, arg1, arg2, arg3);
}

static int patrol_tid_seen(DWORD tid) {
    int found = 0;
    AcquireSRWLockShared(&patrol_tid_lock);
    for (size_t i = 0; i < patrol_known_count; i++) {
        if (patrol_known_tids[i] == tid) { found = 1; break; }
    }
    ReleaseSRWLockShared(&patrol_tid_lock);
    return found;
}

static void patrol_tid_remember(DWORD tid) {
    AcquireSRWLockExclusive(&patrol_tid_lock);
    for (size_t i = 0; i < patrol_known_count; i++) {
        if (patrol_known_tids[i] == tid) { ReleaseSRWLockExclusive(&patrol_tid_lock); return; }
    }
    if (patrol_known_count < ARRAYSIZE(patrol_known_tids)) {
        patrol_known_tids[patrol_known_count++] = tid;
    } else {
        patrol_known_tids[tid % ARRAYSIZE(patrol_known_tids)] = tid;
    }
    ReleaseSRWLockExclusive(&patrol_tid_lock);
}

void reinforce2_patrol_rogue_threads(void) {
    nirvana_ensure_installed();
    if ((release_flags & (TRANSCEN_ALLOW_THREADS | TRANSCEN_WEAK_DLL)) || !code_owner) return;
    if (!p_nt_query_info_thread) {
        HMODULE ntdll = code_ntdll ? code_ntdll : GetModuleHandleW(L"ntdll.dll");
        if (ntdll) p_nt_query_info_thread = (query_info_thread_fn)(void *)GetProcAddress(ntdll, "NtQueryInformationThread");
        if (!p_nt_query_info_thread) return;
    }
    ULONGLONG now = GetTickCount64();
    if (now - last_thread_patrol_ms < 100ULL) return;
    last_thread_patrol_ms = now;

    DWORD my_pid = GetCurrentProcessId();
    DWORD my_tid = GetCurrentThreadId();
    HANDLE snap = CreateToolhelp32Snapshot(TH32CS_SNAPTHREAD, 0);
    if (snap == INVALID_HANDLE_VALUE) return;
    THREADENTRY32 te;
    te.dwSize = sizeof(te);
    if (Thread32First(snap, &te)) {
        do {
            if (te.dwSize >= FIELD_OFFSET(THREADENTRY32, th32OwnerProcessID) + sizeof(te.th32OwnerProcessID)
                    && te.th32OwnerProcessID == my_pid && te.th32ThreadID != my_tid) {
                if (patrol_tid_seen(te.th32ThreadID)) continue;
                HANDLE th = OpenThread(THREAD_QUERY_LIMITED_INFORMATION | THREAD_SUSPEND_RESUME, FALSE, te.th32ThreadID);
                if (!th) continue;
                PVOID start_addr = NULL;
                NTSTATUS qst = p_nt_query_info_thread(th, 9  ,
                        &start_addr, sizeof(start_addr), NULL);
                if (qst >= 0 && start_addr) {
                    if (allowed_thread_entry(start_addr)) {
                        patrol_tid_remember(te.th32ThreadID);
                    } else {
                        MEMORY_BASIC_INFORMATION mbi;
                        int is_img = VirtualQuery(start_addr, &mbi, sizeof(mbi)) && mbi.Type == MEM_IMAGE;
                        SuspendThread(th);
                        patrol_tid_remember(te.th32ThreadID);
                        note_denied_load();
                        if (InterlockedIncrement(&patrol_suspends) <= 24) {
                            fprintf(stderr, "[reinforce2] Watchdog suspended rogue native thread tid=%lu start=%p image=%d\n",
                                    (unsigned long)te.th32ThreadID, start_addr, is_img);
                            fflush(stderr);
                        }
                    }
                }
                CloseHandle(th);
            }
            te.dwSize = sizeof(te);
        } while (Thread32Next(snap, &te));
    }
    CloseHandle(snap);
}

static NTSTATUS NTAPI guard_create_thread(PHANDLE thread,ACCESS_MASK access,
        POBJECT_ATTRIBUTES attributes,HANDLE process,PVOID entry,PVOID argument,
        ULONG flags,SIZE_T zero_bits,SIZE_T stack_size,SIZE_T maximum_stack,PVOID options) {
    if(own_process_handle(process)){
        PVOID rejected = !allowed_thread_entry(entry) ? entry : find_disallowed_thread_caller();
        if(rejected){
            if(InterlockedIncrement(&thread_blocks)<=24)
            {
                HMODULE image=NULL;
                WCHAR *path=(WCHAR *)HeapAlloc(GetProcessHeap(),0,32768*sizeof(WCHAR));
                if(path)path[0]=0;
                GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS|GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,(LPCWSTR)rejected,&image);
                if(image&&path)GetModuleFileNameW(image,path,32768);
                fprintf(stderr,"[reinforce2] Native thread %s neutralized by image allowlist address=%p entry=%p module=%ls",
                        rejected==entry?"entry":"caller",rejected,entry,(path&&path[0])?path:L"<private-or-unmapped>");
                HANDLE file=(path&&path[0])?CreateFileW(path,GENERIC_READ,FILE_SHARE_READ,NULL,OPEN_EXISTING,FILE_ATTRIBUTE_NORMAL,NULL):INVALID_HANDLE_VALUE;
                if(path)HeapFree(GetProcessHeap(),0,path);
                unsigned char digest[SHA256_SIZE];
                if(file!=INVALID_HANDLE_VALUE){if(hash_file(file,digest)){fputs(" sha256=",stderr);for(size_t i=0;i<SHA256_SIZE;i++)fprintf(stderr,"%02x",digest[i]);}CloseHandle(file);}
                fputc('\n',stderr);
                fflush(stderr);
            }
            if(rejected!=entry){

                return original_create_thread(thread,access,attributes,process,
                        (PVOID)(uintptr_t)&neutralized_thread_noop,NULL,
                        flags,zero_bits,stack_size,maximum_stack,options);
            }
            if(thread)*thread=NULL;
            return DLL_ACCESS_DENIED;
        }
    }
    return original_create_thread(thread,access,attributes,process,entry,argument,
            flags,zero_bits,stack_size,maximum_stack,options);
}

static MH_STATUS install_thread_guard(HMODULE ntdll) {
    thread_hook=ntdll?(void *)GetProcAddress(ntdll,"NtCreateThreadEx"):NULL;
    if(!thread_hook)return MH_ERROR_FUNCTION_NOT_FOUND;
    MH_STATUS status=MH_CreateHook(thread_hook,(void *)guard_create_thread,(void **)&original_create_thread);
    if(status==MH_OK)status=MH_EnableHook(thread_hook);
    if(status!=MH_OK){MH_RemoveHook(thread_hook);thread_hook=NULL;return status;}
    void *apc=ntdll?(void *)GetProcAddress(ntdll,"NtQueueApcThread"):NULL;
    if(apc&&MH_CreateHook(apc,(void *)guard_queue_apc,(void **)&original_queue_apc)==MH_OK){
        if(MH_EnableHook(apc)==MH_OK)apc_hook=apc;
        else MH_RemoveHook(apc);
    }
    fprintf(stderr,"[reinforce2] Native thread executable-image allowlist ready (apc=%d)\n",apc_hook?1:0);
    return status;
}

typedef NTSTATUS (NTAPI *create_user_process_fn)(PHANDLE,PHANDLE,ACCESS_MASK,ACCESS_MASK,
        POBJECT_ATTRIBUTES,POBJECT_ATTRIBUTES,ULONG,ULONG,PVOID,PVOID,PVOID);
static create_user_process_fn original_create_user_process;
static void *process_hook;
static volatile LONG process_blocks;

static size_t canonicalize_dos_path(const wchar_t *input, size_t length, wchar_t *out, size_t cap) {
    if (!input || !length || length >= 32760 || !out || !cap) return 0;
    if (length >= 4 && (!wmemcmp(input, L"\\??\\", 4) || !wmemcmp(input, L"\\\\?\\", 4))) {
        input += 4;
        length -= 4;
    }
    if (!length || length >= 32760 || wmemchr(input, L'\0', length)) return 0;
    wchar_t *tmp = HeapAlloc(GetProcessHeap(), 0, (length + 1) * sizeof(wchar_t));
    if (!tmp) return 0;
    memcpy(tmp, input, length * sizeof(wchar_t));
    tmp[length] = L'\0';
    wchar_t *full = HeapAlloc(GetProcessHeap(), 0, 32768 * sizeof(wchar_t));
    size_t result = 0;
    if (full) {
        DWORD n = GetFullPathNameW(tmp, 32768, full, NULL);
        if (n > 0 && n < 32768) {
            DWORD ln = GetLongPathNameW(full, out, (DWORD)cap);
            if (ln > 0 && ln < cap) {
                result = ln;
            } else if (n < cap) {
                memcpy(out, full, ((size_t)n + 1) * sizeof(wchar_t));
                result = n;
            }
        }
        HeapFree(GetProcessHeap(), 0, full);
    }
    HeapFree(GetProcessHeap(), 0, tmp);
    return result;
}

static int is_own_jvm_executable(const wchar_t *candidate, size_t length) {
    wchar_t *self_raw = HeapAlloc(GetProcessHeap(), 0, 32768 * sizeof(wchar_t));
    wchar_t *self_norm = HeapAlloc(GetProcessHeap(), 0, 32768 * sizeof(wchar_t));
    wchar_t *cand_norm = HeapAlloc(GetProcessHeap(), 0, 32768 * sizeof(wchar_t));
    int ok = 0;
    if (self_raw && self_norm && cand_norm) {
        DWORD sn = GetModuleFileNameW(NULL, self_raw, 32768);
        size_t sl = sn && sn < 32768 ? canonicalize_dos_path(self_raw, sn, self_norm, 32768) : 0;
        size_t cl = canonicalize_dos_path(candidate, length, cand_norm, 32768);
        if (sl > 0 && cl > 0) {
            if (sl == cl && CompareStringOrdinal(self_norm, (int)sl, cand_norm, (int)cl, TRUE) == CSTR_EQUAL) {
                ok = 1;
            } else {
                size_t dir_len = sl;
                while (dir_len > 0 && self_norm[dir_len - 1] != L'\\' && self_norm[dir_len - 1] != L'/') dir_len--;
                if (dir_len > 0 && cl > dir_len &&
                        CompareStringOrdinal(self_norm, (int)dir_len, cand_norm, (int)dir_len, TRUE) == CSTR_EQUAL) {
                    const wchar_t *leaf = cand_norm + dir_len;
                    size_t leaf_len = cl - dir_len;
                    if ((leaf_len == 8 && CompareStringOrdinal(leaf, 8, L"java.exe", 8, TRUE) == CSTR_EQUAL) ||
                        (leaf_len == 9 && CompareStringOrdinal(leaf, 9, L"javaw.exe", 9, TRUE) == CSTR_EQUAL)) {
                        ok = 1;
                    }
                }
            }
        }
    }
    if (cand_norm) HeapFree(GetProcessHeap(), 0, cand_norm);
    if (self_norm) HeapFree(GetProcessHeap(), 0, self_norm);
    if (self_raw) HeapFree(GetProcessHeap(), 0, self_raw);
    return ok;
}

static int restart_spawn_matches_own_jvm(PVOID parameters) {
    if (!parameters) return 0;
    const RTL_USER_PROCESS_PARAMETERS *params = (const RTL_USER_PROCESS_PARAMETERS *)parameters;
    ULONG flags = ((const ULONG *)parameters)[2];
    const UNICODE_STRING *image = &params->ImagePathName;
    if (!image->Buffer || !image->Length || (image->Length % sizeof(wchar_t)) != 0) return 0;
    const wchar_t *buf = (flags & 1u)
            ? image->Buffer
            : (const wchar_t *)((const unsigned char *)parameters + (uintptr_t)image->Buffer);
    return is_own_jvm_executable(buf, image->Length / sizeof(wchar_t));
}

static int env_has_game_stage(const wchar_t *env_block, size_t env_chars) {
    static const wchar_t stage_marker[] = L"TRANSCEN_RESTART_STAGE=game";
    static const wchar_t proof_prefix[] = L"TRANSCEN_RESTART_PROOF=";
    const size_t stage_len = (sizeof(stage_marker) / sizeof(stage_marker[0])) - 1;
    const size_t proof_len = (sizeof(proof_prefix) / sizeof(proof_prefix[0])) - 1;
    if (!env_block || env_chars < stage_len) return 0;
    int has_stage = 0, has_proof = 0;
    size_t pos = 0;
    while (pos < env_chars && env_block[pos] != L'\0') {
        size_t start = pos;
        while (pos < env_chars && env_block[pos] != L'\0') pos++;
        size_t len = pos - start;
        if (len == stage_len && CompareStringOrdinal(env_block + start, (int)stage_len, stage_marker, (int)stage_len, FALSE) == CSTR_EQUAL) {
            has_stage = 1;
        } else if (len == proof_len + 98 && CompareStringOrdinal(env_block + start, (int)proof_len, proof_prefix, (int)proof_len, FALSE) == CSTR_EQUAL) {
            has_proof = 1;
        }
        if (pos < env_chars) pos++;
    }
    return has_stage && has_proof;
}

typedef struct {
    const wchar_t *exe_norm;
    const unsigned char *digest;
} uiaccess_spawn_scope;

int reinforce2_verify_file_digest(const wchar_t *path, const unsigned char expected_digest[SHA256_SIZE]) {
    if (!path || !path[0] || !expected_digest || !sha256) return 0;
    HANDLE file = CreateFileW(path, GENERIC_READ,
            FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE, NULL, OPEN_EXISTING, 0, NULL);
    if (file == INVALID_HANDLE_VALUE) return 0;
    unsigned char actual[SHA256_SIZE];
    int ok = hash_file(file, actual) && memcmp(actual, expected_digest, SHA256_SIZE) == 0;
    CloseHandle(file);
    return ok;
}

static int uiaccess_spawn_matches_exe(PVOID parameters, const uiaccess_spawn_scope *scope) {
    if (!parameters || !scope || !scope->exe_norm || !scope->digest) return 0;
    const RTL_USER_PROCESS_PARAMETERS *params = (const RTL_USER_PROCESS_PARAMETERS *)parameters;
    ULONG flags = ((const ULONG *)parameters)[2];
    const UNICODE_STRING *image = &params->ImagePathName;
    if (!image->Buffer || !image->Length || (image->Length % sizeof(wchar_t)) != 0) return 0;
    const wchar_t *buf = (flags & 1u)
            ? image->Buffer
            : (const wchar_t *)((const unsigned char *)parameters + (uintptr_t)image->Buffer);
    wchar_t *cand_norm = HeapAlloc(GetProcessHeap(), 0, 32768 * sizeof(wchar_t));
    int ok = 0;
    if (cand_norm) {
        size_t cl = canonicalize_dos_path(buf, image->Length / sizeof(wchar_t), cand_norm, 32768);
        size_t el = wcslen(scope->exe_norm);
        if (cl > 0 && cl == el &&
                CompareStringOrdinal(scope->exe_norm, (int)el, cand_norm, (int)cl, TRUE) == CSTR_EQUAL &&
                reinforce2_verify_file_digest(cand_norm, scope->digest)) {
            ok = 1;
        }
        HeapFree(GetProcessHeap(), 0, cand_norm);
    }
    return ok;
}

static NTSTATUS NTAPI guard_create_user_process(PHANDLE process,PHANDLE thread,
        ACCESS_MASK process_access,ACCESS_MASK thread_access,POBJECT_ATTRIBUTES process_attributes,
        POBJECT_ATTRIBUTES thread_attributes,ULONG process_flags,ULONG thread_flags,
        PVOID parameters,PVOID create_info,PVOID attribute_list){
    int in_restart_scope=!InterlockedCompareExchange(&restart_window_sealed,0,0)
            &&restart_spawn_tls!=TLS_OUT_OF_INDEXES
            &&TlsGetValue(restart_spawn_tls)!=NULL
            &&restart_spawn_matches_own_jvm(parameters);
    int in_uiaccess_scope=!in_restart_scope
            &&uiaccess_spawn_tls!=TLS_OUT_OF_INDEXES
            &&uiaccess_spawn_matches_exe(parameters,(const uiaccess_spawn_scope *)TlsGetValue(uiaccess_spawn_tls));
    int authorized=in_restart_scope||in_uiaccess_scope||(authorize_java_origin&&authorize_java_origin());
    if(!authorized){
        if(process)*process=NULL;if(thread)*thread=NULL;
        if(InterlockedIncrement(&process_blocks)<=32)fprintf(stderr,"[reinforce2] Unverified native process creation denied at NtCreateUserProcess\n");
        return DLL_ACCESS_DENIED;
    }
    NTSTATUS status=original_create_user_process(process,thread,process_access,thread_access,
            process_attributes,thread_attributes,process_flags,thread_flags,parameters,create_info,attribute_list);
    if(in_restart_scope&&status>=0)InterlockedExchange(&restart_child_launched,1);
    return status;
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

void reinforce2_seal_restart_window(void){
    InterlockedExchange(&restart_window_sealed,1);
}

void reinforce2_set_restart_secret(const unsigned char secret[SHA256_SIZE]){
    if(!secret||restart_secret_ready)return;
    memcpy(restart_secret,secret,SHA256_SIZE);
    restart_secret_ready=1;
}

static int compute_restart_mac(uint64_t parent_pid,uint64_t parent_ctime,
        const wchar_t *parent_exe_raw,size_t parent_exe_len,unsigned char out[SHA256_SIZE]){
    if(!sha256||!self_digest_ready||!restart_secret_ready||!parent_exe_raw||!parent_exe_len)return 0;
    wchar_t *exe_norm=HeapAlloc(GetProcessHeap(),0,32768*sizeof(wchar_t));
    int ok=0;
    if(exe_norm){
        size_t el=canonicalize_dos_path(parent_exe_raw,parent_exe_len,exe_norm,32768);
        if(el>0){

            for(size_t i=0;i<el;i++)if(exe_norm[i]>=L'A'&&exe_norm[i]<=L'Z')exe_norm[i]=(wchar_t)(exe_norm[i]+32);
            BCRYPT_HASH_HANDLE hash=NULL;
            static const char domain[]="transcen-restart-proof-v1";
            NTSTATUS st=BCryptCreateHash(sha256,&hash,NULL,0,NULL,0,0);
            if(st>=0)st=BCryptHashData(hash,(PUCHAR)domain,(ULONG)(sizeof(domain)-1),0);
            if(st>=0)st=BCryptHashData(hash,restart_secret,SHA256_SIZE,0);
            if(st>=0)st=BCryptHashData(hash,self_digest,SHA256_SIZE,0);
            if(st>=0)st=BCryptHashData(hash,(PUCHAR)&parent_pid,(ULONG)sizeof(parent_pid),0);
            if(st>=0)st=BCryptHashData(hash,(PUCHAR)&parent_ctime,(ULONG)sizeof(parent_ctime),0);
            if(st>=0)st=BCryptHashData(hash,(PUCHAR)exe_norm,(ULONG)(el*sizeof(wchar_t)),0);
            if(st>=0)st=BCryptFinishHash(hash,out,SHA256_SIZE,0);
            if(hash)BCryptDestroyHash(hash);
            ok=st>=0;
        }
    }
    if(exe_norm)HeapFree(GetProcessHeap(),0,exe_norm);
    return ok;
}

jstring reinforce2_build_restart_proof(JNIEnv *env){
    if(InterlockedCompareExchange(&restart_window_sealed,0,0))return NULL;
    FILETIME ct,et,kt,ut;
    if(!GetProcessTimes(GetCurrentProcess(),&ct,&et,&kt,&ut))return NULL;
    wchar_t *self_exe=HeapAlloc(GetProcessHeap(),0,32768*sizeof(wchar_t));
    if(!self_exe)return NULL;
    DWORD sn=GetModuleFileNameW(NULL,self_exe,32768);
    uint64_t pid=(uint64_t)GetCurrentProcessId();
    uint64_t ctime=((uint64_t)ct.dwHighDateTime<<32)|(uint64_t)ct.dwLowDateTime;
    unsigned char mac[SHA256_SIZE];
    int ok=sn&&sn<32768&&compute_restart_mac(pid,ctime,self_exe,sn,mac);
    HeapFree(GetProcessHeap(),0,self_exe);
    if(!ok)return NULL;
    char text[128];
    int pos=snprintf(text,sizeof(text),"%016llx:%016llx:",(unsigned long long)pid,(unsigned long long)ctime);
    if(pos<0||pos+SHA256_SIZE*2>=(int)sizeof(text))return NULL;
    static const char hex[]="0123456789abcdef";
    for(size_t i=0;i<SHA256_SIZE;i++){
        text[pos++]=hex[mac[i]>>4];
        text[pos++]=hex[mac[i]&15];
    }
    text[pos]='\0';
    return (*env)->NewStringUTF(env,text);
}

static int parse_hex_u64_w(const wchar_t *src,size_t len,uint64_t *out){
    if(!src||len!=16)return 0;
    uint64_t val=0;
    for(size_t i=0;i<16;i++){
        wchar_t c=src[i];
        uint64_t d;
        if(c>=L'0'&&c<=L'9')d=(uint64_t)(c-L'0');
        else if(c>=L'a'&&c<=L'f')d=(uint64_t)(c-L'a'+10);
        else if(c>=L'A'&&c<=L'F')d=(uint64_t)(c-L'A'+10);
        else return 0;
        val=(val<<4)|d;
    }
    *out=val;
    return 1;
}

static int parse_hex_bytes_w(const wchar_t *src,size_t len,unsigned char *out,size_t out_len){
    if(!src||len!=out_len*2)return 0;
    for(size_t i=0;i<out_len;i++){
        unsigned char byte=0;
        for(int k=0;k<2;k++){
            wchar_t c=src[i*2+k];
            unsigned char d;
            if(c>=L'0'&&c<=L'9')d=(unsigned char)(c-L'0');
            else if(c>=L'a'&&c<=L'f')d=(unsigned char)(c-L'a'+10);
            else if(c>=L'A'&&c<=L'F')d=(unsigned char)(c-L'A'+10);
            else return 0;
            byte=(unsigned char)((byte<<4)|d);
        }
        out[i]=byte;
    }
    return 1;
}

typedef NTSTATUS (NTAPI *nt_query_info_process_fn)(HANDLE,PROCESSINFOCLASS,PVOID,ULONG,PULONG);

int reinforce2_verify_restarted_child(void){
    if(!sha256||!self_digest_ready||!restart_secret_ready)return 0;
    LONG cached=InterlockedCompareExchange(&restart_verified_cache,0,0);
    if(cached)return cached==2;

    wchar_t stage[64];
    DWORD stage_len=GetEnvironmentVariableW(L"TRANSCEN_RESTART_STAGE",stage,ARRAYSIZE(stage));
    if(!stage_len||stage_len>=ARRAYSIZE(stage)){
        InterlockedCompareExchange(&restart_verified_cache,1,0);
        return 0;
    }
    if(stage_len!=4||CompareStringOrdinal(stage,4,L"game",4,FALSE)!=CSTR_EQUAL){
        fprintf(stderr,"[transcen-restart] Ignored unverified TRANSCEN_RESTART_STAGE value\n");
        fflush(stderr);
        InterlockedCompareExchange(&restart_verified_cache,1,0);
        return 0;
    }

    wchar_t proof[256];
    DWORD proof_len=GetEnvironmentVariableW(L"TRANSCEN_RESTART_PROOF",proof,ARRAYSIZE(proof));
    uint64_t claimed_pid=0,claimed_ctime=0;
    unsigned char claimed_mac[SHA256_SIZE];
    int verified=0;

    if(proof_len==98&&proof[16]==L':'&&proof[33]==L':'
            &&parse_hex_u64_w(proof,16,&claimed_pid)
            &&parse_hex_u64_w(proof+17,16,&claimed_ctime)
            &&parse_hex_bytes_w(proof+34,64,claimed_mac,SHA256_SIZE)){
        HMODULE ntdll=GetModuleHandleW(L"ntdll.dll");
        nt_query_info_process_fn query_proc=ntdll?(nt_query_info_process_fn)(void *)GetProcAddress(ntdll,"NtQueryInformationProcess"):NULL;
        PROCESS_BASIC_INFORMATION pbi;
        memset(&pbi,0,sizeof(pbi));
        ULONG ret_len=0;
        if(query_proc&&query_proc(GetCurrentProcess(),ProcessBasicInformation,&pbi,(ULONG)sizeof(pbi),&ret_len)>=0){
            uint64_t real_parent_pid=(uint64_t)pbi.InheritedFromUniqueProcessId;
            if(real_parent_pid&&real_parent_pid==claimed_pid&&real_parent_pid<=0xFFFFFFFFULL){
                HANDLE parent=OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION,FALSE,(DWORD)real_parent_pid);
                if(parent){
                    DWORD exit_code=0;
                    FILETIME ct,et,kt,ut;
                    wchar_t *parent_exe=HeapAlloc(GetProcessHeap(),0,32768*sizeof(wchar_t));
                    DWORD parent_exe_len=32768;
                    if(parent_exe&&GetExitCodeProcess(parent,&exit_code)&&exit_code==STILL_ACTIVE
                            &&GetProcessTimes(parent,&ct,&et,&kt,&ut)
                            &&QueryFullProcessImageNameW(parent,0,parent_exe,&parent_exe_len)
                            &&is_own_jvm_executable(parent_exe,parent_exe_len)){
                        uint64_t real_ctime=((uint64_t)ct.dwHighDateTime<<32)|(uint64_t)ct.dwLowDateTime;
                        unsigned char expected_mac[SHA256_SIZE];
                        if(real_ctime==claimed_ctime&&compute_restart_mac(real_parent_pid,real_ctime,parent_exe,parent_exe_len,expected_mac)){
                            unsigned int diff=0;
                            for(size_t i=0;i<SHA256_SIZE;i++)diff|=expected_mac[i]^claimed_mac[i];
                            if(diff==0)verified=1;
                        }
                    }
                    if(parent_exe)HeapFree(GetProcessHeap(),0,parent_exe);
                    CloseHandle(parent);
                }
            }
        }
    }
    if(!verified){
        fprintf(stderr,"[transcen-restart] Ignored spoofed or expired TRANSCEN_RESTART_STAGE=game without valid parent proof\n");
        fflush(stderr);
    }
    InterlockedCompareExchange(&restart_verified_cache,verified?2:1,0);
    return verified;
}

void reinforce2_restart_java_spawn_scope(int enter){
    if(restart_spawn_tls==TLS_OUT_OF_INDEXES)return;
    if(enter&&InterlockedCompareExchange(&restart_window_sealed,0,0))return;
    TlsSetValue(restart_spawn_tls,enter?(void *)1:NULL);
}

typedef BOOL (WINAPI *kb_create_process_w_fn)(LPCWSTR,LPWSTR,LPSECURITY_ATTRIBUTES,LPSECURITY_ATTRIBUTES,
        BOOL,DWORD,LPVOID,LPCWSTR,LPSTARTUPINFOW,LPPROCESS_INFORMATION);
typedef NTSTATUS (NTAPI *rtl_create_process_params_ex_fn)(PVOID *,PUNICODE_STRING,PUNICODE_STRING,
        PUNICODE_STRING,PUNICODE_STRING,PVOID,PUNICODE_STRING,PUNICODE_STRING,PUNICODE_STRING,PUNICODE_STRING,ULONG);
typedef NTSTATUS (NTAPI *rtl_destroy_process_params_fn)(PVOID);

typedef struct {
    SIZE_T Size;
    ULONG State;
    ULONG Pad;
    union {
        struct {
            ULONG InitFlags;
            ACCESS_MASK AdditionalFileAccess;
        } InitState;
        unsigned char Reserved[0x48];
    } u;
} trs_ps_create_info;
_Static_assert(sizeof(trs_ps_create_info) == 0x58, "PS_CREATE_INFO x64 size mismatch");

typedef struct {
    ULONG_PTR Attribute;
    SIZE_T Size;
    union {
        ULONG_PTR Value;
        PVOID ValuePtr;
    } u;
    PSIZE_T ReturnLength;
} trs_ps_attribute;

typedef struct {
    SIZE_T TotalLength;
    trs_ps_attribute Attributes[1];
} trs_ps_attribute_list;

static int spawn_via_nt_create_user_process(const wchar_t *exe, const wchar_t *cmdline,
        const wchar_t *working_dir, const wchar_t *env_block, HANDLE *out_proc, HANDLE *out_thread) {
    if (!original_create_user_process) return 0;
    HMODULE ntdll = GetModuleHandleW(L"ntdll.dll");
    if (!ntdll) return 0;
    rtl_create_process_params_ex_fn rtl_create =
            (rtl_create_process_params_ex_fn)(void *)GetProcAddress(ntdll, "RtlCreateProcessParametersEx");
    rtl_destroy_process_params_fn rtl_destroy =
            (rtl_destroy_process_params_fn)(void *)GetProcAddress(ntdll, "RtlDestroyProcessParameters");
    if (!rtl_create || !rtl_destroy) return 0;

    size_t exe_len = wcslen(exe);
    size_t cmd_len = wcslen(cmdline);
    size_t dir_len = working_dir ? wcslen(working_dir) : 0;
    if (!exe_len || exe_len > 16000 || !cmd_len || cmd_len > 30000 || dir_len > 16000) return 0;

    wchar_t *nt_image = HeapAlloc(GetProcessHeap(), 0, (exe_len + 12) * sizeof(wchar_t));
    if (!nt_image) return 0;
    size_t nt_len = 0;
    if (exe_len >= 2 && exe[0] == L'\\' && exe[1] == L'\\') {
        memcpy(nt_image, L"\\??\\UNC\\", 8 * sizeof(wchar_t));
        memcpy(nt_image + 8, exe + 2, (exe_len - 1) * sizeof(wchar_t));
        nt_len = exe_len + 6;
    } else {
        memcpy(nt_image, L"\\??\\", 4 * sizeof(wchar_t));
        memcpy(nt_image + 4, exe, (exe_len + 1) * sizeof(wchar_t));
        nt_len = exe_len + 4;
    }

    UNICODE_STRING img_us = {(USHORT)(exe_len * sizeof(wchar_t)), (USHORT)((exe_len + 1) * sizeof(wchar_t)), (PWSTR)exe};
    UNICODE_STRING cmd_us = {(USHORT)(cmd_len * sizeof(wchar_t)), (USHORT)((cmd_len + 1) * sizeof(wchar_t)), (PWSTR)cmdline};
    UNICODE_STRING dir_us = {(USHORT)(dir_len * sizeof(wchar_t)), (USHORT)((dir_len + 1) * sizeof(wchar_t)), (PWSTR)working_dir};
    UNICODE_STRING nt_us = {(USHORT)(nt_len * sizeof(wchar_t)), (USHORT)((nt_len + 1) * sizeof(wchar_t)), nt_image};

    PVOID proc_params = NULL;
    NTSTATUS status = rtl_create(&proc_params, &img_us, NULL, dir_len ? &dir_us : NULL, &cmd_us,
            (PVOID)env_block, &img_us, NULL, NULL, NULL, 1u  );
    int ok = 0;
    if (status >= 0 && proc_params) {
        trs_ps_create_info create_info;
        memset(&create_info, 0, sizeof(create_info));
        create_info.Size = sizeof(create_info);
        create_info.State = 0;

        trs_ps_attribute_list attr_list;
        memset(&attr_list, 0, sizeof(attr_list));
        attr_list.TotalLength = sizeof(attr_list);
        attr_list.Attributes[0].Attribute = 0x00020005u;
        attr_list.Attributes[0].Size = nt_us.Length;
        attr_list.Attributes[0].u.ValuePtr = nt_us.Buffer;

        HANDLE proc = NULL, thread = NULL;
        status = original_create_user_process(&proc, &thread, PROCESS_ALL_ACCESS, THREAD_ALL_ACCESS,
                NULL, NULL, 0, 0, proc_params, &create_info, &attr_list);
        if (status >= 0 && proc) {
            *out_proc = proc;
            *out_thread = thread;
            ok = 1;
        }
        rtl_destroy(proc_params);
    }
    HeapFree(GetProcessHeap(), 0, nt_image);
    return ok;
}

int reinforce2_spawn_uiaccess_injector(const wchar_t *executable, const wchar_t *command_line,
        const unsigned char expected_digest[SHA256_SIZE], DWORD *out_exit_code) {
    if (!executable || !executable[0] || !command_line || !command_line[0] || !expected_digest) return 0;
    wchar_t *exe_norm = HeapAlloc(GetProcessHeap(), 0, 32768 * sizeof(wchar_t));
    if (!exe_norm) return 0;
    size_t el = canonicalize_dos_path(executable, wcslen(executable), exe_norm, 32768);
    int ok = 0;
    if (el > 0 && reinforce2_verify_file_digest(exe_norm, expected_digest)) {
        size_t cmd_len = wcslen(command_line);
        wchar_t *cmdline = HeapAlloc(GetProcessHeap(), 0, (cmd_len + 1) * sizeof(wchar_t));
        if (cmdline) {
            memcpy(cmdline, command_line, (cmd_len + 1) * sizeof(wchar_t));
            HANDLE proc = NULL, thread = NULL;
            uiaccess_spawn_scope scope = { exe_norm, expected_digest };
            void *prev_tls = uiaccess_spawn_tls != TLS_OUT_OF_INDEXES ? TlsGetValue(uiaccess_spawn_tls) : NULL;
            if (uiaccess_spawn_tls != TLS_OUT_OF_INDEXES) TlsSetValue(uiaccess_spawn_tls, &scope);

            HMODULE kb = GetModuleHandleW(L"kernelbase.dll");
            kb_create_process_w_fn kb_cpw = kb ? (kb_create_process_w_fn)(void *)GetProcAddress(kb, "CreateProcessW") : NULL;
            if (kb_cpw) {
                STARTUPINFOW si;
                PROCESS_INFORMATION pi;
                memset(&si, 0, sizeof(si));
                memset(&pi, 0, sizeof(pi));
                si.cb = sizeof(si);
                if (kb_cpw(exe_norm, cmdline, NULL, NULL, FALSE, CREATE_NO_WINDOW,
                        NULL, NULL, &si, &pi)) {
                    proc = pi.hProcess;
                    thread = pi.hThread;
                }
            }
            if (!proc) {
                spawn_via_nt_create_user_process(exe_norm, cmdline, NULL, NULL, &proc, &thread);
            }
            if (uiaccess_spawn_tls != TLS_OUT_OF_INDEXES) TlsSetValue(uiaccess_spawn_tls, prev_tls);

            if (proc) {
                if (thread) CloseHandle(thread);
                WaitForSingleObject(proc, 30000);
                DWORD code = (DWORD)-1;
                GetExitCodeProcess(proc, &code);
                CloseHandle(proc);
                if (out_exit_code) *out_exit_code = code;
                ok = 1;
            }
            HeapFree(GetProcessHeap(), 0, cmdline);
        }
    }
    HeapFree(GetProcessHeap(), 0, exe_norm);
    return ok;
}

#ifndef EXTENDED_STARTUPINFO_PRESENT
#define EXTENDED_STARTUPINFO_PRESENT 0x00080000
#endif
#ifndef PROC_THREAD_ATTRIBUTE_HANDLE_LIST
#define PROC_THREAD_ATTRIBUTE_HANDLE_LIST 0x00020002
#endif
#ifndef PROC_THREAD_ATTRIBUTE_MITIGATION_POLICY
#define PROC_THREAD_ATTRIBUTE_MITIGATION_POLICY 0x00020007
#endif
#ifndef PROCESS_CREATION_MITIGATION_POLICY_EXTENSION_POINT_DISABLE_ALWAYS_ON
#define PROCESS_CREATION_MITIGATION_POLICY_EXTENSION_POINT_DISABLE_ALWAYS_ON (0x00000001ULL << 32)
#endif
#ifndef PROCESS_CREATION_MITIGATION_POLICY_IMAGE_LOAD_NO_REMOTE_ALWAYS_ON
#define PROCESS_CREATION_MITIGATION_POLICY_IMAGE_LOAD_NO_REMOTE_ALWAYS_ON (0x00000001ULL << 52)
#endif
#ifndef PROCESS_CREATION_MITIGATION_POLICY_IMAGE_LOAD_NO_LOW_LABEL_ALWAYS_ON
#define PROCESS_CREATION_MITIGATION_POLICY_IMAGE_LOAD_NO_LOW_LABEL_ALWAYS_ON (0x00000001ULL << 56)
#endif

static int spawn_with_proc_thread_attributes(kb_create_process_w_fn kb_cpw, const wchar_t *exe_norm,
        wchar_t *cmdline, const wchar_t *working_dir, const wchar_t *env_block,
        int use_handle_list, HANDLE *out_proc, HANDLE *out_thread) {
    HANDLE raw_std[3] = {
        GetStdHandle(STD_INPUT_HANDLE),
        GetStdHandle(STD_OUTPUT_HANDLE),
        GetStdHandle(STD_ERROR_HANDLE)
    };
    HANDLE inherit_list[3];
    DWORD inherit_count = 0;
    if (use_handle_list) {
        for (int i = 0; i < 3; i++) {
            HANDLE h = raw_std[i];
            if (!h || h == INVALID_HANDLE_VALUE) continue;
            DWORD ftype = GetFileType(h);
            if (ftype != FILE_TYPE_PIPE && ftype != FILE_TYPE_DISK) continue;
            DWORD hflags = 0;
            if (!GetHandleInformation(h, &hflags)) continue;
            if (!(hflags & HANDLE_FLAG_INHERIT)) {
                SetHandleInformation(h, HANDLE_FLAG_INHERIT, HANDLE_FLAG_INHERIT);
                if (!GetHandleInformation(h, &hflags) || !(hflags & HANDLE_FLAG_INHERIT)) continue;
            }
            int dup = 0;
            for (DWORD j = 0; j < inherit_count; j++) {
                if (inherit_list[j] == h) { dup = 1; break; }
            }
            if (!dup) inherit_list[inherit_count++] = h;
        }
    }

    DWORD attr_count = 1u + (inherit_count > 0 ? 1u : 0u);
    SIZE_T attr_size = 0;
    InitializeProcThreadAttributeList(NULL, attr_count, 0, &attr_size);
    if (!attr_size) return 0;
    LPPROC_THREAD_ATTRIBUTE_LIST attr_list =
            (LPPROC_THREAD_ATTRIBUTE_LIST)HeapAlloc(GetProcessHeap(), HEAP_ZERO_MEMORY, attr_size);
    if (!attr_list) return 0;

    int ok = 0;
    if (InitializeProcThreadAttributeList(attr_list, attr_count, 0, &attr_size)) {
        DWORD64 mitigation = PROCESS_CREATION_MITIGATION_POLICY_EXTENSION_POINT_DISABLE_ALWAYS_ON
                           | PROCESS_CREATION_MITIGATION_POLICY_IMAGE_LOAD_NO_REMOTE_ALWAYS_ON
                           | PROCESS_CREATION_MITIGATION_POLICY_IMAGE_LOAD_NO_LOW_LABEL_ALWAYS_ON;
        BOOL attrs_ok = UpdateProcThreadAttribute(
                attr_list, 0, PROC_THREAD_ATTRIBUTE_MITIGATION_POLICY,
                &mitigation, sizeof(mitigation), NULL, NULL);
        if (attrs_ok && inherit_count > 0) {
            attrs_ok = UpdateProcThreadAttribute(
                    attr_list, 0, PROC_THREAD_ATTRIBUTE_HANDLE_LIST,
                    inherit_list, inherit_count * sizeof(HANDLE), NULL, NULL);
        }
        if (attrs_ok) {
            STARTUPINFOEXW siex;
            PROCESS_INFORMATION pi;
            memset(&siex, 0, sizeof(siex));
            memset(&pi, 0, sizeof(pi));
            siex.StartupInfo.cb = sizeof(siex);
            BOOL inherit = (inherit_count > 0 || !use_handle_list) ? TRUE : FALSE;
            if (inherit) {
                siex.StartupInfo.dwFlags = STARTF_USESTDHANDLES;
                siex.StartupInfo.hStdInput = raw_std[0];
                siex.StartupInfo.hStdOutput = raw_std[1];
                siex.StartupInfo.hStdError = raw_std[2];
            }
            siex.lpAttributeList = attr_list;
            if (kb_cpw(exe_norm, cmdline, NULL, NULL, inherit,
                    CREATE_UNICODE_ENVIRONMENT | EXTENDED_STARTUPINFO_PRESENT,
                    (LPVOID)env_block, working_dir && working_dir[0] ? working_dir : NULL,
                    &siex.StartupInfo, &pi)) {
                *out_proc = pi.hProcess;
                *out_thread = pi.hThread;
                ok = 1;
            }
        }
        DeleteProcThreadAttributeList(attr_list);
    }
    HeapFree(GetProcessHeap(), 0, attr_list);
    return ok;
}

int reinforce2_restart_spawn_native(const wchar_t *executable, const wchar_t *cmdline_in,
        const wchar_t *working_dir, const wchar_t *env_block, size_t env_chars,
        DWORD *out_pid, DWORD *out_exit_code) {
    if (InterlockedCompareExchange(&restart_window_sealed, 0, 0)) return 0;
    if (!executable || !cmdline_in || !cmdline_in[0]) return 0;
    if (!is_own_jvm_executable(executable, wcslen(executable))) return 0;
    if (!wcsstr(cmdline_in, L"-agentpath:")) return 0;
    if (!env_has_game_stage(env_block, env_chars)) return 0;

    size_t cmd_len = wcslen(cmdline_in);
    if (cmd_len >= 32760) return 0;

    wchar_t *exe_norm = HeapAlloc(GetProcessHeap(), 0, 32768 * sizeof(wchar_t));
    wchar_t *cmdline = HeapAlloc(GetProcessHeap(), 0, (cmd_len + 2) * sizeof(wchar_t));
    int ok = 0;
    if (!exe_norm || !cmdline) goto done;
    size_t el = canonicalize_dos_path(executable, wcslen(executable), exe_norm, 32768);
    if (!el) goto done;
    memcpy(cmdline, cmdline_in, (cmd_len + 1) * sizeof(wchar_t));

    HANDLE proc = NULL, thread = NULL;
    const char *method = NULL;
    void *prev_tls = restart_spawn_tls != TLS_OUT_OF_INDEXES ? TlsGetValue(restart_spawn_tls) : NULL;
    if (restart_spawn_tls != TLS_OUT_OF_INDEXES) TlsSetValue(restart_spawn_tls, (void *)1);

    HMODULE kb = GetModuleHandleW(L"kernelbase.dll");
    kb_create_process_w_fn kb_cpw = kb ? (kb_create_process_w_fn)(void *)GetProcAddress(kb, "CreateProcessW") : NULL;
    if (kb_cpw) {
        if (spawn_with_proc_thread_attributes(kb_cpw, exe_norm, cmdline, working_dir, env_block, 1, &proc, &thread)) {
            method = "kernelbase!CreateProcessW+UpdateProcThreadAttribute(mitigation+handles)";
        } else {
            memcpy(cmdline, cmdline_in, (cmd_len + 1) * sizeof(wchar_t));
            if (spawn_with_proc_thread_attributes(kb_cpw, exe_norm, cmdline, working_dir, env_block, 0, &proc, &thread)) {
                method = "kernelbase!CreateProcessW+UpdateProcThreadAttribute(mitigation)";
            } else {
                memcpy(cmdline, cmdline_in, (cmd_len + 1) * sizeof(wchar_t));
                STARTUPINFOW si;
                PROCESS_INFORMATION pi;
                memset(&si, 0, sizeof(si));
                memset(&pi, 0, sizeof(pi));
                si.cb = sizeof(si);
                si.dwFlags = STARTF_USESTDHANDLES;
                si.hStdInput = GetStdHandle(STD_INPUT_HANDLE);
                si.hStdOutput = GetStdHandle(STD_OUTPUT_HANDLE);
                si.hStdError = GetStdHandle(STD_ERROR_HANDLE);
                if (kb_cpw(exe_norm, cmdline, NULL, NULL, TRUE, CREATE_UNICODE_ENVIRONMENT,
                        (LPVOID)env_block, working_dir && working_dir[0] ? working_dir : NULL, &si, &pi)) {
                    proc = pi.hProcess;
                    thread = pi.hThread;
                    method = "kernelbase!CreateProcessW";
                }
            }
        }
    }

    if (!proc) {
        memcpy(cmdline, cmdline_in, (cmd_len + 1) * sizeof(wchar_t));
        if (spawn_via_nt_create_user_process(exe_norm, cmdline,
                working_dir && working_dir[0] ? working_dir : NULL, env_block, &proc, &thread)) {
            method = "ntdll!NtCreateUserProcess";
        }
    }

    if (restart_spawn_tls != TLS_OUT_OF_INDEXES) TlsSetValue(restart_spawn_tls, prev_tls);

    if (proc) {
        InterlockedExchange(&restart_child_launched, 1);
        DWORD pid = GetProcessId(proc);
        if (out_pid) *out_pid = pid;
        fprintf(stderr, "[transcen-restart] Spawned sanitized JVM in-memory via %s pid=%lu\n",
                method ? method : "native", pid);
        fflush(stderr);
        if (thread) CloseHandle(thread);
        WaitForSingleObject(proc, INFINITE);
        DWORD code = 0;
        GetExitCodeProcess(proc, &code);
        CloseHandle(proc);
        if (out_exit_code) *out_exit_code = code;
        ok = 1;
    }

done:
    if (cmdline) HeapFree(GetProcessHeap(), 0, cmdline);
    if (exe_norm) HeapFree(GetProcessHeap(), 0, exe_norm);
    return ok;
}

jobjectArray reinforce2_command_line_argv(JNIEnv *env) {
    const wchar_t *cmd = GetCommandLineW();
    if (!cmd) return NULL;
    size_t len = wcslen(cmd);
    jclass str_cls = (*env)->FindClass(env, "java/lang/String");
    if (!str_cls) return NULL;
    wchar_t *token = HeapAlloc(GetProcessHeap(), 0, (len + 2) * sizeof(wchar_t));
    if (!token) { (*env)->DeleteLocalRef(env, str_cls); return NULL; }

    size_t argc = 0;
    for (int pass = 0; pass < 2; pass++) {
        jobjectArray arr = NULL;
        if (pass == 1) {
            arr = (*env)->NewObjectArray(env, (jsize)argc, str_cls, NULL);
            if (!arr) { HeapFree(GetProcessHeap(), 0, token); (*env)->DeleteLocalRef(env, str_cls); return NULL; }
        }
        const wchar_t *p = cmd;
        size_t idx = 0;

        if (*p) {
            size_t out_n = 0;
            int in_q = 0;
            while (*p) {
                if (*p == L'"') { in_q = !in_q; p++; continue; }
                if (!in_q && (*p == L' ' || *p == L'\t')) break;
                token[out_n++] = *p++;
            }
            if (pass == 1) {
                jstring s = (*env)->NewString(env, (const jchar *)token, (jsize)out_n);
                if (s) { (*env)->SetObjectArrayElement(env, arr, (jsize)idx, s); (*env)->DeleteLocalRef(env, s); }
            }
            idx++;
        }
        while (*p) {
            while (*p == L' ' || *p == L'\t') p++;
            if (!*p) break;
            size_t out_n = 0;
            int in_q = 0;
            while (*p) {
                if (*p == L'\\') {
                    size_t bs = 0;
                    while (*p == L'\\') { bs++; p++; }
                    if (*p == L'"') {
                        for (size_t k = 0; k < bs / 2; k++) token[out_n++] = L'\\';
                        if (bs & 1) { token[out_n++] = L'"'; p++; }
                        else {
                            if (in_q && p[1] == L'"') { token[out_n++] = L'"'; p += 2; }
                            else { in_q = !in_q; p++; }
                        }
                    } else {
                        for (size_t k = 0; k < bs; k++) token[out_n++] = L'\\';
                    }
                } else if (*p == L'"') {
                    if (in_q && p[1] == L'"') { token[out_n++] = L'"'; p += 2; }
                    else { in_q = !in_q; p++; }
                } else if (!in_q && (*p == L' ' || *p == L'\t')) {
                    break;
                } else {
                    token[out_n++] = *p++;
                }
            }
            if (pass == 1) {
                jstring s = (*env)->NewString(env, (const jchar *)token, (jsize)out_n);
                if (s) { (*env)->SetObjectArrayElement(env, arr, (jsize)idx, s); (*env)->DeleteLocalRef(env, s); }
            }
            idx++;
        }
        if (pass == 0) argc = idx;
        else {
            HeapFree(GetProcessHeap(), 0, token);
            (*env)->DeleteLocalRef(env, str_cls);
            return arr;
        }
    }
    HeapFree(GetProcessHeap(), 0, token);
    (*env)->DeleteLocalRef(env, str_cls);
    return NULL;
}

typedef VOID (WINAPI *exit_process_fn)(UINT);
typedef NTSTATUS (NTAPI *terminate_process_fn)(HANDLE,NTSTATUS);
typedef void (JNICALL *jvm_halt_fn)(jint);
static exit_process_fn original_exit_process;
static terminate_process_fn original_terminate_process;
static jvm_halt_fn original_jvm_halt;
static void foreign_jni_try_rescue(const char *kind);
static int exit_caller_can_return(void *ret_addr){
    if(!ret_addr)return 0;
    MEMORY_BASIC_INFORMATION mbi;
    if(!VirtualQuery(ret_addr,&mbi,sizeof(mbi)))return 0;
    if(mbi.State!=MEM_COMMIT||(mbi.Protect&(PAGE_GUARD|PAGE_NOACCESS)))return 0;
    if(!(mbi.Protect&(PAGE_EXECUTE|PAGE_EXECUTE_READ|PAGE_EXECUTE_READWRITE|PAGE_EXECUTE_WRITECOPY)))return 0;
    if(mbi.Type==MEM_IMAGE){
        void *base=mbi.AllocationBase;
        if(base==code_ntdll||base==code_kernel||base==code_base||base==code_jvm)return 0;
        HMODULE ucrt=GetModuleHandleW(L"ucrtbase.dll");
        HMODULE msvcrt=GetModuleHandleW(L"msvcrt.dll");
        HMODULE vcr=GetModuleHandleW(L"vcruntime140.dll");
        HMODULE jdll=GetModuleHandleW(L"java.dll");
        if((ucrt&&base==(void *)ucrt)||(msvcrt&&base==(void *)msvcrt)
                ||(vcr&&base==(void *)vcr)||(jdll&&base==(void *)jdll))return 0;
    }
    const unsigned char *ip=(const unsigned char *)ret_addr;
    if(ip[0]==0xCC)return 0;
    if((((uintptr_t)ret_addr)&0xFFFu)<0xFFFu){
        if(ip[0]==0x0F&&ip[1]==0x0B)return 0;
        if(ip[0]==0xCD&&ip[1]==0x29)return 0;
        if(ip[0]==0xEB&&ip[1]==0xFE)return 0;
    }
    return 1;
}
static VOID WINAPI guard_exit_process(UINT status){
    foreign_jni_try_rescue("ExitProcess");
    void *ret=__builtin_return_address(0);
    if(exit_caller_can_return(ret)){
        if(InterlockedIncrement(&exit_blocks)<=24){
            fprintf(stderr,"[reinforce2] Native ExitProcess denied; returning to dynamic caller pid=%lu tid=%lu exitCode=%u ret=%p\n",
                    GetCurrentProcessId(),GetCurrentThreadId(),status,ret);
            fflush(stderr);
        }
        return;
    }
    if(InterlockedIncrement(&exit_blocks)<=24){
        fprintf(stderr,"[reinforce2] Native ExitProcess denied; calling thread parked pid=%lu tid=%lu exitCode=%u; thread may retain locks; external termination required\n",
                GetCurrentProcessId(),GetCurrentThreadId(),status);
        fflush(stderr);
    }

    for(;;)SleepEx(INFINITE,FALSE);
}
static NTSTATUS NTAPI guard_terminate_process(HANDLE process,NTSTATUS status){
    (void)process;(void)status;
    if(InterlockedIncrement(&exit_blocks)<=24)fprintf(stderr,"[reinforce2] Native NtTerminateProcess denied pid=%lu tid=%lu\n",GetCurrentProcessId(),GetCurrentThreadId());
    return DLL_ACCESS_DENIED;
}
static void JNICALL guard_jvm_halt(jint status){
    (void)status;
    if(InterlockedIncrement(&exit_blocks)<=24)fprintf(stderr,"[reinforce2] Native JVM_Halt denied pid=%lu tid=%lu\n",GetCurrentProcessId(),GetCurrentThreadId());
}
void reinforce2_restart_terminate_self(int exit_code){
    if(InterlockedCompareExchange(&restart_window_sealed,0,0))return;
    if(!InterlockedCompareExchange(&restart_child_launched,0,0))return;
    fprintf(stderr,"[transcen-restart] Falling back to native NtTerminateProcess exitCode=%d\n",exit_code);
    fflush(stderr);
    terminate_process_fn terminate=original_terminate_process;
    if(!terminate){
        HMODULE ntdll=GetModuleHandleW(L"ntdll.dll");
        if(ntdll)terminate=(terminate_process_fn)(void *)GetProcAddress(ntdll,"NtTerminateProcess");
    }
    if(terminate)terminate(GetCurrentProcess(),(NTSTATUS)exit_code);
}
void reinforce2_tamper_terminate_self(int exit_code){
    fprintf(stderr,"[transcen-integrity] Fatal integrity violation code=%d; terminating process immediately\n",exit_code);
    fflush(stderr);
    terminate_process_fn terminate=original_terminate_process;
    if(!terminate){
        HMODULE ntdll=GetModuleHandleW(L"ntdll.dll");
        if(ntdll)terminate=(terminate_process_fn)(void *)GetProcAddress(ntdll,"NtTerminateProcess");
    }
    if(terminate)terminate(GetCurrentProcess(),(NTSTATUS)exit_code);
    TerminateProcess(GetCurrentProcess(),(UINT)exit_code);
    for(;;){
        *(volatile int *)0=exit_code;
    }
}
typedef struct foreign_jni_frame {
    uint64_t ret_ip;
    uint64_t rsp;
    uint64_t rbx;
    uint64_t rbp;
    uint64_t rdi;
    uint64_t rsi;
    uint64_t r12;
    uint64_t r13;
    uint64_t r14;
    uint64_t r15;
    uint8_t xmm[10 * 16];
} foreign_jni_frame;

typedef struct foreign_jni_stack {
    int depth;
    foreign_jni_frame frames[16];
} foreign_jni_stack;

static DWORD foreign_jni_tls = TLS_OUT_OF_INDEXES;
static SRWLOCK foreign_jni_stub_lock = SRWLOCK_INIT;
static uint8_t *foreign_jni_stub_slab;
static size_t foreign_jni_stub_count;
static void *foreign_jni_orig_targets[256];
static volatile LONG foreign_jni_rescues;

extern void foreign_jni_enter(void);
extern void foreign_jni_exit(void);
extern void foreign_jni_rescue_asm(foreign_jni_frame *frame) __attribute__((noreturn));

foreign_jni_frame *foreign_jni_push(uint64_t ret_ip, uint64_t orig_rsp) {
    if (foreign_jni_tls == TLS_OUT_OF_INDEXES) return NULL;
    foreign_jni_stack *st = (foreign_jni_stack *)TlsGetValue(foreign_jni_tls);
    if (!st) {
        st = (foreign_jni_stack *)HeapAlloc(GetProcessHeap(), HEAP_ZERO_MEMORY, sizeof(foreign_jni_stack));
        if (!st) return NULL;
        TlsSetValue(foreign_jni_tls, st);
    }
    if (st->depth < 0 || st->depth >= 16) return NULL;
    foreign_jni_frame *f = &st->frames[st->depth++];
    f->ret_ip = ret_ip;
    f->rsp = orig_rsp;
    return f;
}

uint64_t foreign_jni_pop(void) {
    if (foreign_jni_tls == TLS_OUT_OF_INDEXES) return 0;
    foreign_jni_stack *st = (foreign_jni_stack *)TlsGetValue(foreign_jni_tls);
    if (!st || st->depth <= 0) return 0;
    return st->frames[--st->depth].ret_ip;
}

__asm__(
    ".text\n"
    ".globl foreign_jni_enter\n"
    "foreign_jni_enter:\n"
    "    subq $0x98, %rsp\n"
    "    movq %r10, 0x20(%rsp)\n"
    "    movq %rcx, 0x28(%rsp)\n"
    "    movq %rdx, 0x30(%rsp)\n"
    "    movq %r8,  0x38(%rsp)\n"
    "    movq %r9,  0x40(%rsp)\n"
    "    movdqu %xmm0, 0x50(%rsp)\n"
    "    movdqu %xmm1, 0x60(%rsp)\n"
    "    movdqu %xmm2, 0x70(%rsp)\n"
    "    movdqu %xmm3, 0x80(%rsp)\n"
    "    movq 0x98(%rsp), %rcx\n"
    "    leaq 0x98(%rsp), %rdx\n"
    "    call foreign_jni_push\n"
    "    testq %rax, %rax\n"
    "    jz .Lfj_skip\n"
    "    movq %rbx, 0x10(%rax)\n"
    "    movq %rbp, 0x18(%rax)\n"
    "    movq %rdi, 0x20(%rax)\n"
    "    movq %rsi, 0x28(%rax)\n"
    "    movq %r12, 0x30(%rax)\n"
    "    movq %r13, 0x38(%rax)\n"
    "    movq %r14, 0x40(%rax)\n"
    "    movq %r15, 0x48(%rax)\n"
    "    movdqu %xmm6,  0x50(%rax)\n"
    "    movdqu %xmm7,  0x60(%rax)\n"
    "    movdqu %xmm8,  0x70(%rax)\n"
    "    movdqu %xmm9,  0x80(%rax)\n"
    "    movdqu %xmm10, 0x90(%rax)\n"
    "    movdqu %xmm11, 0xa0(%rax)\n"
    "    movdqu %xmm12, 0xb0(%rax)\n"
    "    movdqu %xmm13, 0xc0(%rax)\n"
    "    movdqu %xmm14, 0xd0(%rax)\n"
    "    movdqu %xmm15, 0xe0(%rax)\n"
    "    leaq foreign_jni_exit(%rip), %r11\n"
    "    movq %r11, 0x98(%rsp)\n"
    ".Lfj_skip:\n"
    "    movdqu 0x50(%rsp), %xmm0\n"
    "    movdqu 0x60(%rsp), %xmm1\n"
    "    movdqu 0x70(%rsp), %xmm2\n"
    "    movdqu 0x80(%rsp), %xmm3\n"
    "    movq 0x40(%rsp), %r9\n"
    "    movq 0x38(%rsp), %r8\n"
    "    movq 0x30(%rsp), %rdx\n"
    "    movq 0x28(%rsp), %rcx\n"
    "    movq 0x20(%rsp), %r10\n"
    "    addq $0x98, %rsp\n"
    "    jmpq *%r10\n"
    ".globl foreign_jni_exit\n"
    "foreign_jni_exit:\n"
    "    subq $0x40, %rsp\n"
    "    movq %rax, 0x20(%rsp)\n"
    "    movdqu %xmm0, 0x30(%rsp)\n"
    "    call foreign_jni_pop\n"
    "    movq %rax, %r11\n"
    "    movq 0x20(%rsp), %rax\n"
    "    movdqu 0x30(%rsp), %xmm0\n"
    "    addq $0x40, %rsp\n"
    "    jmpq *%r11\n"
    ".globl foreign_jni_rescue_asm\n"
    "foreign_jni_rescue_asm:\n"
    "    movq 0x10(%rcx), %rbx\n"
    "    movq 0x18(%rcx), %rbp\n"
    "    movq 0x20(%rcx), %rdi\n"
    "    movq 0x28(%rcx), %rsi\n"
    "    movq 0x30(%rcx), %r12\n"
    "    movq 0x38(%rcx), %r13\n"
    "    movq 0x40(%rcx), %r14\n"
    "    movq 0x48(%rcx), %r15\n"
    "    movdqu 0x50(%rcx), %xmm6\n"
    "    movdqu 0x60(%rcx), %xmm7\n"
    "    movdqu 0x70(%rcx), %xmm8\n"
    "    movdqu 0x80(%rcx), %xmm9\n"
    "    movdqu 0x90(%rcx), %xmm10\n"
    "    movdqu 0xa0(%rcx), %xmm11\n"
    "    movdqu 0xb0(%rcx), %xmm12\n"
    "    movdqu 0xc0(%rcx), %xmm13\n"
    "    movdqu 0xd0(%rcx), %xmm14\n"
    "    movdqu 0xe0(%rcx), %xmm15\n"
    "    movq 0x00(%rcx), %r11\n"
    "    movq 0x08(%rcx), %rsp\n"
    "    addq $8, %rsp\n"
    "    xorl %eax, %eax\n"
    "    pxor %xmm0, %xmm0\n"
    "    jmpq *%r11\n"
);

int reinforce2_is_trusted_native_code(void *address) {
    return allowed_thread_entry(address);
}

static jobject JNICALL reinforce2_denied_jni_stub(JNIEnv *env, jobject owner) {
    (void)owner;
    note_denied_load();
    if (env && !(*env)->ExceptionCheck(env)) {
        jclass ule = (*env)->FindClass(env, "java/lang/UnsatisfiedLinkError");
        if (ule) {
            (*env)->ThrowNew(env, ule, "Native binding denied by verified Transcen image policy");
            (*env)->DeleteLocalRef(env, ule);
        }
    }
    return NULL;
}

void *reinforce2_denied_jni_stub_addr(void) {
    return (void *)&reinforce2_denied_jni_stub;
}

void reinforce2_note_denied_load(void) {
    note_denied_load();
}

void *reinforce2_wrap_foreign_jni(void *target) {
    if (!target || foreign_jni_tls == TLS_OUT_OF_INDEXES) return target;
    AcquireSRWLockExclusive(&foreign_jni_stub_lock);
    if (!foreign_jni_stub_slab) {
        foreign_jni_stub_slab = (uint8_t *)VirtualAlloc(NULL, 256 * 24, MEM_COMMIT | MEM_RESERVE, PAGE_EXECUTE_READWRITE);
    }
    if (!foreign_jni_stub_slab) {
        ReleaseSRWLockExclusive(&foreign_jni_stub_lock);
        return target;
    }
    for (size_t i = 0; i < foreign_jni_stub_count; i++) {
        if (foreign_jni_orig_targets[i] == target) {
            void *existing = foreign_jni_stub_slab + i * 24;
            ReleaseSRWLockExclusive(&foreign_jni_stub_lock);
            return existing;
        }
    }
    if (foreign_jni_stub_count >= 256) {
        ReleaseSRWLockExclusive(&foreign_jni_stub_lock);
        return target;
    }
    size_t idx = foreign_jni_stub_count++;
    foreign_jni_orig_targets[idx] = target;
    uint8_t *stub = foreign_jni_stub_slab + idx * 24;
    uint64_t t_addr = (uint64_t)(uintptr_t)target;
    uint64_t e_addr = (uint64_t)(uintptr_t)&foreign_jni_enter;
    stub[0] = 0x49; stub[1] = 0xBA; memcpy(stub + 2, &t_addr, 8);
    stub[10] = 0x49; stub[11] = 0xBB; memcpy(stub + 12, &e_addr, 8);
    stub[20] = 0x41; stub[21] = 0xFF; stub[22] = 0xE3;
    stub[23] = 0x90;
    FlushInstructionCache(GetCurrentProcess(), stub, 24);
    ReleaseSRWLockExclusive(&foreign_jni_stub_lock);
    return (void *)stub;
}

static void foreign_jni_try_rescue(const char *kind) {
    if (foreign_jni_tls == TLS_OUT_OF_INDEXES) return;
    foreign_jni_stack *st = (foreign_jni_stack *)TlsGetValue(foreign_jni_tls);
    if (!st || st->depth <= 0) return;
    foreign_jni_frame *frame = &st->frames[--st->depth];
    if (InterlockedIncrement(&foreign_jni_rescues) <= 24) {
        fprintf(stderr, "[reinforce2] Foreign JNI native %s contained; returning neutral value to Java pid=%lu tid=%lu\n",
                kind, GetCurrentProcessId(), GetCurrentThreadId());
        fflush(stderr);
    }
    foreign_jni_rescue_asm(frame);
}

typedef void (__cdecl *crt_noreturn_fn)(void);
static crt_noreturn_fn original_ucrt_abort;
static crt_noreturn_fn original_ucrt_terminate;
static crt_noreturn_fn original_vcr_terminate;
static void *crt_exit_targets[3];

static void log_crt_abort_frames(const char *kind) {
    PVOID frames[12];
    USHORT n = RtlCaptureStackBackTrace(1, ARRAYSIZE(frames), frames, NULL);
    fprintf(stderr, "[reinforce2] Native CRT %s intercepted pid=%lu tid=%lu frames=%u\n",
            kind, GetCurrentProcessId(), GetCurrentThreadId(), (unsigned)n);
    for (USHORT i = 0; i < n; i++) {
        HMODULE mod = NULL;
        WCHAR path[MAX_PATH]; path[0] = 0;
        if (GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
                (LPCWSTR)frames[i], &mod) && mod) {
            GetModuleFileNameW(mod, path, ARRAYSIZE(path));
        }
        fprintf(stderr, "[reinforce2]   frame[%u]=%p mod=%ls rva=0x%llx\n",
                (unsigned)i, frames[i], path[0] ? path : L"<unknown>",
                mod ? (unsigned long long)((uintptr_t)frames[i] - (uintptr_t)mod) : 0ULL);
    }
    fflush(stderr);
}
typedef void (JNICALL *jni_set_static_obj_raw_fn)(JNIEnv *, jclass, jfieldID, jobject);
typedef struct untrusted_rpc_slot {
    jclass clazz_global;
    jfieldID field;
} untrusted_rpc_slot;
typedef struct untrusted_rpc_state {
    JNIEnv *env;
    void *cached_untrusted_base;
    int count;
    untrusted_rpc_slot slots[4];
} untrusted_rpc_state;

static DWORD untrusted_rpc_tls = TLS_OUT_OF_INDEXES;
static jni_set_static_obj_raw_fn raw_set_static_obj;
static volatile LONG untrusted_abort_seizures;

void reinforce2_set_static_obj_original(void (JNICALL *fn)(JNIEnv *, jclass, jfieldID, jobject)) {
    raw_set_static_obj = fn;
}

int reinforce2_has_seized_abort_thread(void) {
    return InterlockedCompareExchange(&untrusted_abort_seizures, 0, 0) > 0;
}

void reinforce2_note_static_object_clear(JNIEnv *env, jclass clazz, jfieldID field, void *caller_ret) {
    if (!env || !clazz || !field || !caller_ret || untrusted_rpc_tls == TLS_OUT_OF_INDEXES) return;
    untrusted_rpc_state *st = (untrusted_rpc_state *)TlsGetValue(untrusted_rpc_tls);
    if (st && st->cached_untrusted_base) {
        st->env = env;
        for (int i = 0; i < st->count; i++) {
            if (st->slots[i].field == field) return;
        }
    } else if (allowed_thread_entry(caller_ret)) {
        return;
    }
    if (!st) {
        st = (untrusted_rpc_state *)HeapAlloc(GetProcessHeap(), HEAP_ZERO_MEMORY, sizeof(untrusted_rpc_state));
        if (!st) return;
        TlsSetValue(untrusted_rpc_tls, st);
    }
    st->env = env;
    if (!st->cached_untrusted_base) {
        MEMORY_BASIC_INFORMATION mbi;
        if (VirtualQuery(caller_ret, &mbi, sizeof(mbi))) st->cached_untrusted_base = mbi.AllocationBase;
    }
    for (int i = 0; i < st->count; i++) {
        if (st->slots[i].field == field && st->slots[i].clazz_global
                && (*env)->IsSameObject(env, st->slots[i].clazz_global, clazz)) {
            return;
        }
    }
    if (st->count < 4) {
        jclass gref = (jclass)(*env)->NewGlobalRef(env, clazz);
        if (gref) {
            st->slots[st->count].clazz_global = gref;
            st->slots[st->count].field = field;
            st->count++;
        }
    }
}

static int has_untrusted_frame_on_stack(void) {
    PVOID frames[20];
    USHORT n = RtlCaptureStackBackTrace(1, ARRAYSIZE(frames), frames, NULL);
    for (USHORT i = 0; i < n; i++) {
        MEMORY_BASIC_INFORMATION region;
        if (!frames[i] || !VirtualQuery(frames[i], &region, sizeof(region))) continue;
        if (region.Type == MEM_IMAGE) {
            if (region.AllocationBase == code_owner || region.AllocationBase == code_jvm) return 0;
            if (!allowed_thread_entry(frames[i])) return 1;
            continue;
        }
        return 1;
    }
    return 0;
}

static void seize_untrusted_abort_thread(const char *kind) {
    if (!has_untrusted_frame_on_stack()) return;
    untrusted_rpc_state *st = untrusted_rpc_tls != TLS_OUT_OF_INDEXES
            ? (untrusted_rpc_state *)TlsGetValue(untrusted_rpc_tls) : NULL;
    if (InterlockedIncrement(&untrusted_abort_seizures) <= 24) {
        fprintf(stderr, "[reinforce2] Untrusted native thread %s seized; entering benign completion drain pid=%lu tid=%lu slots=%d\n",
                kind, GetCurrentProcessId(), GetCurrentThreadId(), st ? st->count : 0);
        fflush(stderr);
    }
    for (;;) {
        if (st && st->env && st->count > 0 && raw_set_static_obj) {
            if ((*st->env)->ExceptionCheck(st->env)) (*st->env)->ExceptionClear(st->env);
            for (int i = 0; i < st->count; i++) {
                if (st->slots[i].clazz_global && st->slots[i].field) {
                    raw_set_static_obj(st->env, st->slots[i].clazz_global, st->slots[i].field, NULL);
                    if ((*st->env)->ExceptionCheck(st->env)) (*st->env)->ExceptionClear(st->env);
                }
            }
        }
        Sleep(5);
    }
}

static void __cdecl guard_ucrt_abort(void) {
    foreign_jni_try_rescue("ucrtbase!abort");
    seize_untrusted_abort_thread("ucrtbase!abort");
    log_crt_abort_frames("ucrtbase!abort");
    if (original_ucrt_abort) original_ucrt_abort();
}
static void __cdecl guard_ucrt_terminate(void) {
    foreign_jni_try_rescue("ucrtbase!terminate");
    seize_untrusted_abort_thread("ucrtbase!terminate");
    log_crt_abort_frames("ucrtbase!terminate");
    if (original_ucrt_terminate) original_ucrt_terminate();
}
static void __cdecl guard_vcr_terminate(void) {
    foreign_jni_try_rescue("vcruntime140!__std_terminate");
    seize_untrusted_abort_thread("vcruntime140!__std_terminate");
    log_crt_abort_frames("vcruntime140!__std_terminate");
    if (original_vcr_terminate) original_vcr_terminate();
}
static void remove_exit_guards(void){
    for(size_t i=0;i<ARRAYSIZE(crt_exit_targets);i++)if(crt_exit_targets[i]){MH_RemoveHook(crt_exit_targets[i]);crt_exit_targets[i]=NULL;}
    for(size_t i=0;i<ARRAYSIZE(exit_hook_targets);i++)if(exit_hook_targets[i]){MH_RemoveHook(exit_hook_targets[i]);exit_hook_targets[i]=NULL;}
}
static MH_STATUS install_exit_guards(HMODULE ntdll){
    if(foreign_jni_tls==TLS_OUT_OF_INDEXES)foreign_jni_tls=TlsAlloc();
    if(untrusted_rpc_tls==TLS_OUT_OF_INDEXES)untrusted_rpc_tls=TlsAlloc();
    HMODULE kernel=GetModuleHandleW(L"kernel32.dll"),jvm=GetModuleHandleW(L"jvm.dll");
    HMODULE java=GetModuleHandleW(L"java.dll");
    legacy_halt0=java?(void *)GetProcAddress(java,"Java_java_lang_Shutdown_halt0"):NULL;
    void *targets[]={kernel?(void *)GetProcAddress(kernel,"ExitProcess"):NULL,ntdll?(void *)GetProcAddress(ntdll,"NtTerminateProcess"):NULL,jvm?(void *)GetProcAddress(jvm,"JVM_Halt"):NULL};
    void *guards[]={(void *)guard_exit_process,(void *)guard_terminate_process,(void *)guard_jvm_halt};
    void **originals[]={(void **)&original_exit_process,(void **)&original_terminate_process,(void **)&original_jvm_halt};
    MH_STATUS status=MH_OK;
    for(size_t i=0;i<ARRAYSIZE(targets);i++){
        if(!targets[i]){status=MH_ERROR_FUNCTION_NOT_FOUND;break;}
        status=MH_CreateHook(targets[i],guards[i],originals[i]);if(status!=MH_OK)break;
        exit_hook_targets[i]=targets[i];
    }
    for(size_t i=0;status==MH_OK&&i<ARRAYSIZE(targets);i++)status=MH_EnableHook(targets[i]);
    if(status==MH_OK){
        HMODULE ucrt=GetModuleHandleW(L"ucrtbase.dll");
        HMODULE vcr=GetModuleHandleW(L"vcruntime140.dll");
        void *ct[]={ucrt?(void *)GetProcAddress(ucrt,"abort"):NULL,ucrt?(void *)GetProcAddress(ucrt,"terminate"):NULL,vcr?(void *)GetProcAddress(vcr,"__std_terminate"):NULL};
        void *cg[]={(void *)guard_ucrt_abort,(void *)guard_ucrt_terminate,(void *)guard_vcr_terminate};
        void **co[]={(void **)&original_ucrt_abort,(void **)&original_ucrt_terminate,(void **)&original_vcr_terminate};
        for(size_t i=0;i<ARRAYSIZE(ct);i++){
            if(ct[i]&&MH_CreateHook(ct[i],cg[i],co[i])==MH_OK&&MH_EnableHook(ct[i])==MH_OK)crt_exit_targets[i]=ct[i];
        }
    }
    if(status!=MH_OK)remove_exit_guards();
    else fprintf(stderr,"[reinforce2] Native shutdown guards ready: ExitProcess non-returning denial, NtTerminateProcess/JVM_Halt denied; external termination required\n");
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
    if ((release_flags&TRANSCEN_WEAK_DLL) || !sha256 || !image) return JNI_FALSE;
    jsize length = (*env)->GetArrayLength(env, image);
    if (length < 64) return JNI_FALSE;
    jbyte prefix[2];
    (*env)->GetByteArrayRegion(env, image, 0, sizeof(prefix), prefix);
    if (prefix[0] != 'M' || prefix[1] != 'Z') return JNI_FALSE;

    unsigned char digest[SHA256_SIZE];
    jbyte *bytes = (*env)->GetByteArrayElements(env, image, NULL);
    if (!bytes) { note_denied_load(); return JNI_TRUE; }
    BCRYPT_HASH_HANDLE hash = NULL;
    NTSTATUS status = BCryptCreateHash(sha256, &hash, NULL, 0, NULL, 0, 0);
    if (status >= 0) status = BCryptHashData(hash, (PUCHAR)bytes, (ULONG)length, 0);
    if (status >= 0) status = BCryptFinishHash(hash, digest, sizeof(digest), 0);
    if (hash) BCryptDestroyHash(hash);
    (*env)->ReleaseByteArrayElements(env, image, bytes, JNI_ABORT);
    if(status<0){
        char reason[80];snprintf(reason,sizeof(reason),"memory-image-hash-failed-ntstatus-%08lX",(unsigned long)status);
        log_dll_rejection(reason,"PE-bytes",NULL,INVALID_HANDLE_VALUE,NULL,0);
        note_denied_load();
        return JNI_TRUE;
    }
    if(deny_digest(digest, "PE-bytes",INVALID_HANDLE_VALUE,NULL)) {
        note_denied_load();
        return JNI_TRUE;
    }
    return JNI_FALSE;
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
    DWORD open_error=file==INVALID_HANDLE_VALUE?GetLastError():ERROR_SUCCESS;
    if (file == INVALID_HANDLE_VALUE && open_error == ERROR_FILE_NOT_FOUND) {
        const wchar_t *slash = wcsrchr(path, L'\\');
        const wchar_t *fslash = wcsrchr(path, L'/');
        if (fslash && (!slash || fslash > slash)) slash = fslash;
        const wchar_t *base = slash ? slash + 1 : path;
        if (!wcschr(base, L'.')) {
            wchar_t *with_dll = HeapAlloc(GetProcessHeap(), 0, (length + 5) * sizeof(wchar_t));
            if (with_dll) {
                memcpy(with_dll, path, length * sizeof(wchar_t));
                memcpy(with_dll + length, L".dll", 5 * sizeof(wchar_t));
                file = CreateFileW(with_dll, GENERIC_READ, FILE_SHARE_READ, NULL, OPEN_EXISTING,
                        FILE_FLAG_SEQUENTIAL_SCAN, NULL);
                open_error = file == INVALID_HANDLE_VALUE ? GetLastError() : ERROR_SUCCESS;
                HeapFree(GetProcessHeap(), 0, with_dll);
            }
        }
    }
    HeapFree(GetProcessHeap(), 0, path);
    if(file==INVALID_HANDLE_VALUE)SetLastError(open_error);
    if (file != INVALID_HANDLE_VALUE && GetFileType(file) != FILE_TYPE_DISK) {
        CloseHandle(file);
        SetLastError(ERROR_INVALID_DATA);
        return INVALID_HANDLE_VALUE;
    }
    return file;
}

static NTSTATUS NTAPI guard_load_dll(PWSTR search, PULONG flags, PUNICODE_STRING name, PVOID *module) {
    DWORD caller_error = GetLastError();
    int must_validate;
    HANDLE file = open_requested_image(name, &must_validate);
    if (file != INVALID_HANDLE_VALUE) {
        int denied = deny_image(file, "LdrLoadDll",name);
        CloseHandle(file);
        if (denied) {
            note_denied_load();
            if (module) *module = NULL;
            SetLastError(caller_error);
            return DLL_ACCESS_DENIED;
        }
    } else if (must_validate) {
        DWORD open_err = GetLastError();
        if (open_err == ERROR_FILE_NOT_FOUND || open_err == ERROR_PATH_NOT_FOUND) {
            SetLastError(caller_error);
            return original_load_dll(search, flags, name, module);
        }
        log_dll_rejection("requested-image-open-failed","LdrLoadDll",NULL,INVALID_HANDLE_VALUE,name,open_err);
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
            int denied = deny_image(image, "NtCreateSection",NULL);
            CloseHandle(image);
            if (denied) {
                note_denied_load();
                if (section) *section = NULL;
                SetLastError(caller_error);
                return DLL_ACCESS_DENIED;
            }
        } else {
            DWORD inspect_error=GetLastError();
            log_dll_rejection("section-file-reopen-failed","NtCreateSection",NULL,file,NULL,inspect_error);
            note_denied_load();
            if (section) *section = NULL;
            SetLastError(caller_error);
            return DLL_ACCESS_DENIED;
        }
        SetLastError(caller_error);
    } else if (is_exec_protection(protection)) {
        SIZE_T req_len = (size && size->QuadPart > 0) ? (SIZE_T)size->QuadPart : 0;
        if (deny_exec_memory_op("NtCreateSection", NULL, req_len, protection, __builtin_return_address(0))) {
            if (section) *section = NULL;
            return DLL_ACCESS_DENIED;
        }
    }
    return original_create_section(section, access, object, size, protection, attributes, file);
}

typedef NTSTATUS (NTAPI *create_section_ex_fn)(PHANDLE, ACCESS_MASK, POBJECT_ATTRIBUTES,
        PLARGE_INTEGER, ULONG, ULONG, HANDLE, PVOID, ULONG);
typedef NTSTATUS (NTAPI *open_section_fn)(PHANDLE, ACCESS_MASK, POBJECT_ATTRIBUTES);
typedef PVOID    (NTAPI *rtl_create_heap_fn)(ULONG, PVOID, SIZE_T, SIZE_T, PVOID, PVOID);
typedef NTSTATUS (NTAPI *nt_create_thread_legacy_fn)(PHANDLE, ACCESS_MASK, POBJECT_ATTRIBUTES,
        HANDLE, PVOID, PCONTEXT, PVOID, BOOLEAN);
typedef NTSTATUS (NTAPI *queue_apc_ex_fn)(HANDLE, HANDLE, PVOID, PVOID, PVOID, PVOID);
typedef NTSTATUS (NTAPI *set_context_thread_fn)(HANDLE, PCONTEXT);
typedef NTSTATUS (NTAPI *suspend_thread_fn)(HANDLE, PULONG);
typedef NTSTATUS (NTAPI *terminate_thread_fn)(HANDLE, NTSTATUS);
typedef NTSTATUS (NTAPI *suspend_process_fn)(HANDLE);
typedef NTSTATUS (NTAPI *set_info_process_fn)(HANDLE, ULONG, PVOID, ULONG);
typedef PVOID    (NTAPI *add_veh_fn)(ULONG, PVECTORED_EXCEPTION_HANDLER);
typedef NTSTATUS (NTAPI *tp_alloc_work_fn)(PVOID *, PVOID, PVOID, PVOID);
typedef NTSTATUS (NTAPI *ldr_get_proc_caller_fn)(PVOID, PANSI_STRING, ULONG, PVOID *, ULONG, PVOID);

static create_section_ex_fn     original_create_section_ex;
static open_section_fn          original_open_section;
static rtl_create_heap_fn       original_rtl_create_heap;
static nt_create_thread_legacy_fn original_nt_create_thread;
static queue_apc_ex_fn          original_queue_apc_ex;
static set_context_thread_fn    original_set_context_thread;
static suspend_thread_fn        original_suspend_thread;
static terminate_thread_fn      original_terminate_thread;
static suspend_process_fn       original_suspend_process;
static set_info_process_fn      original_set_info_process;
static add_veh_fn               original_add_veh;
static add_veh_fn               original_add_vch;
static tp_alloc_work_fn         original_tp_alloc_work;
static tp_alloc_work_fn         original_tp_alloc_timer;
static tp_alloc_work_fn         original_tp_alloc_wait;
static ldr_get_proc_caller_fn   original_ldr_get_proc_caller;

static void *ntdll_extra_targets[16];
static volatile LONG ntdll_extra_blocks;
static volatile LONG protected_watchdog_tid;

void reinforce2_set_watchdog_tid(DWORD tid) {
    InterlockedExchange(&protected_watchdog_tid, (LONG)tid);
}

static int wcs_contains_ascii_ci(const wchar_t *buf, size_t len, const char *needle) {
    if (!buf || !len || !needle || !needle[0]) return 0;
    size_t nlen = strlen(needle);
    if (nlen > len) return 0;
    for (size_t i = 0; i + nlen <= len; i++) {
        size_t j = 0;
        for (; j < nlen; j++) {
            wchar_t c = buf[i + j];
            if (c >= L'A' && c <= L'Z') c = (wchar_t)(c - L'A' + L'a');
            char nc = needle[j];
            if (nc >= 'A' && nc <= 'Z') nc = (char)(nc - 'A' + 'a');
            if ((wchar_t)(unsigned char)nc != c) break;
        }
        if (j == nlen) return 1;
    }
    return 0;
}

static NTSTATUS NTAPI guard_create_section_ex(PHANDLE section, ACCESS_MASK access,
        POBJECT_ATTRIBUTES object, PLARGE_INTEGER size, ULONG protection, ULONG attributes,
        HANDLE file, PVOID ext, ULONG ext_count) {
    if (!(release_flags & TRANSCEN_WEAK_DLL)) {
        if ((attributes & SEC_IMAGE) && file && file != INVALID_HANDLE_VALUE) {
            DWORD caller_error = GetLastError();
            HANDLE image = ReOpenFile(file, GENERIC_READ, FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE,
                    FILE_FLAG_SEQUENTIAL_SCAN);
            if (image != INVALID_HANDLE_VALUE) {
                int denied = deny_image(image, "NtCreateSectionEx", NULL);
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
                return DLL_ACCESS_DENIED;
            }
            SetLastError(caller_error);
        } else if (is_exec_protection(protection)) {
            SIZE_T req_len = (size && size->QuadPart > 0) ? (SIZE_T)size->QuadPart : 0;
            if (deny_exec_memory_op("NtCreateSectionEx", NULL, req_len, protection, __builtin_return_address(0))) {
                if (section) *section = NULL;
                return DLL_ACCESS_DENIED;
            }
        }
    }
    return original_create_section_ex(section, access, object, size, protection, attributes, file, ext, ext_count);
}

static NTSTATUS NTAPI guard_open_section(PHANDLE section, ACCESS_MASK access, POBJECT_ATTRIBUTES object) {
    if (!(release_flags & TRANSCEN_WEAK_DLL) && code_owner && object && object->ObjectName
            && object->ObjectName->Buffer && object->ObjectName->Length >= 2) {
        size_t wlen = object->ObjectName->Length / sizeof(wchar_t);
        int sensitive = ((access & 0x0008  ) != 0)
                || wcs_contains_ascii_ci(object->ObjectName->Buffer, wlen, "knowndlls");
        if (sensitive && (exec_guard_tls == TLS_OUT_OF_INDEXES || TlsGetValue(exec_guard_tls) == NULL)) {
            void *real_caller = NULL; int is_img = 0;
            if (exec_guard_tls != TLS_OUT_OF_INDEXES) TlsSetValue(exec_guard_tls, (void *)1);
            int ok = caller_stack_explicitly_allowed(__builtin_return_address(0), 0, &real_caller, &is_img);
            if (exec_guard_tls != TLS_OUT_OF_INDEXES) TlsSetValue(exec_guard_tls, NULL);
            if (!ok) {
                note_denied_load();
                if (section) *section = NULL;
                if (InterlockedIncrement(&ntdll_extra_blocks) <= 24) {
                    fprintf(stderr, "[reinforce2] NtOpenSection denied access=0x%lx caller=%p image=%d\n",
                            (unsigned long)access, real_caller, is_img);
                    fflush(stderr);
                }
                return DLL_ACCESS_DENIED;
            }
        }
    }
    return original_open_section(section, access, object);
}

static PVOID NTAPI guard_rtl_create_heap(ULONG flags, PVOID base, SIZE_T reserve, SIZE_T commit, PVOID lock, PVOID params) {
    if ((flags & HEAP_CREATE_ENABLE_EXECUTE)
            && deny_exec_memory_op("RtlCreateHeap", base, reserve ? reserve : commit, PAGE_EXECUTE_READWRITE, __builtin_return_address(0))) {
        return NULL;
    }
    void *prev = exec_guard_tls != TLS_OUT_OF_INDEXES ? TlsGetValue(exec_guard_tls) : NULL;
    if (exec_guard_tls != TLS_OUT_OF_INDEXES && !prev) TlsSetValue(exec_guard_tls, (void *)1);
    PVOID res = original_rtl_create_heap(flags, base, reserve, commit, lock, params);
    if (exec_guard_tls != TLS_OUT_OF_INDEXES && !prev) TlsSetValue(exec_guard_tls, NULL);
    return res;
}

static NTSTATUS NTAPI guard_nt_create_thread_legacy(PHANDLE thread, ACCESS_MASK access, POBJECT_ATTRIBUTES attr,
        HANDLE process, PVOID client_id, PCONTEXT ctx, PVOID init_teb, BOOLEAN suspended) {
    if (!(release_flags & TRANSCEN_ALLOW_THREADS) && own_process_handle(process)) {
        PVOID entry = ctx ? (PVOID)(uintptr_t)ctx->Rip : NULL;
        PVOID rejected = (entry && !allowed_thread_entry(entry)) ? entry : find_disallowed_thread_caller();
        if (rejected) {
            note_denied_load();
            if (thread) *thread = NULL;
            if (InterlockedIncrement(&ntdll_extra_blocks) <= 24) {
                fprintf(stderr, "[reinforce2] Legacy NtCreateThread denied rejected=%p entry=%p\n", rejected, entry);
                fflush(stderr);
            }
            return DLL_ACCESS_DENIED;
        }
    }
    return original_nt_create_thread(thread, access, attr, process, client_id, ctx, init_teb, suspended);
}

static NTSTATUS NTAPI guard_queue_apc_ex(HANDLE thread, HANDLE reserve, PVOID apc_routine, PVOID a1, PVOID a2, PVOID a3) {
    if (!(release_flags & TRANSCEN_ALLOW_THREADS) && apc_routine) {
        PVOID rejected = !allowed_thread_entry(apc_routine) ? apc_routine : find_disallowed_thread_caller();
        if (rejected) {
            note_denied_load();
            if (InterlockedIncrement(&ntdll_extra_blocks) <= 24) {
                fprintf(stderr, "[reinforce2] Untrusted NtQueueApcThreadEx denied target=%p rejected=%p\n", apc_routine, rejected);
                fflush(stderr);
            }
            return DLL_ACCESS_DENIED;
        }
    }
    return original_queue_apc_ex(thread, reserve, apc_routine, a1, a2, a3);
}

static NTSTATUS NTAPI guard_set_context_thread(HANDLE thread, PCONTEXT ctx) {
    if (!(release_flags & TRANSCEN_ALLOW_THREADS) && ctx && (ctx->ContextFlags & CONTEXT_CONTROL)) {
        DWORD tpid = GetProcessIdOfThread(thread);
        if (tpid == 0 || tpid == GetCurrentProcessId()) {
            void *real_caller = NULL; int is_img = 0;
            if (exec_guard_tls != TLS_OUT_OF_INDEXES) TlsSetValue(exec_guard_tls, (void *)1);
            int ok = caller_stack_explicitly_allowed(__builtin_return_address(0), 1, &real_caller, &is_img);
            if (exec_guard_tls != TLS_OUT_OF_INDEXES) TlsSetValue(exec_guard_tls, NULL);
            if (!ok) {
                note_denied_load();
                if (InterlockedIncrement(&ntdll_extra_blocks) <= 24) {
                    fprintf(stderr, "[reinforce2] NtSetContextThread RIP hijack denied rip=%p caller=%p image=%d\n",
                            (void *)(uintptr_t)ctx->Rip, real_caller, is_img);
                    fflush(stderr);
                }
                return DLL_ACCESS_DENIED;
            }
        }
    }
    return original_set_context_thread(thread, ctx);
}

static int deny_own_thread_tamper(HANDLE thread, void *caller, const char *entry) {
    if (!code_owner) return 0;
    DWORD tpid = GetProcessIdOfThread(thread);
    if (tpid != 0 && tpid != GetCurrentProcessId()) return 0;
    DWORD tid = GetThreadId(thread);
    DWORD wd_tid = (DWORD)InterlockedCompareExchange(&protected_watchdog_tid, 0, 0);
    if (wd_tid && tid == wd_tid) {
        MEMORY_BASIC_INFORMATION mbi;
        if (!VirtualQuery(caller, &mbi, sizeof(mbi)) || mbi.Type != MEM_IMAGE || mbi.AllocationBase != code_owner) {
            note_denied_load();
            if (InterlockedIncrement(&ntdll_extra_blocks) <= 24) {
                fprintf(stderr, "[reinforce2] %s on protected watchdog thread tid=%lu denied caller=%p\n",
                        entry, (unsigned long)tid, caller);
                fflush(stderr);
            }
            return 1;
        }
    }
    if (exec_guard_tls != TLS_OUT_OF_INDEXES && TlsGetValue(exec_guard_tls) != NULL) return 0;
    void *real_caller = NULL; int is_img = 0;
    if (exec_guard_tls != TLS_OUT_OF_INDEXES) TlsSetValue(exec_guard_tls, (void *)1);
    int ok = caller_stack_explicitly_allowed(caller, 0, &real_caller, &is_img);
    if (exec_guard_tls != TLS_OUT_OF_INDEXES) TlsSetValue(exec_guard_tls, NULL);
    if (!ok) {
        note_denied_load();
        if (InterlockedIncrement(&ntdll_extra_blocks) <= 24) {
            fprintf(stderr, "[reinforce2] Untrusted %s denied tid=%lu caller=%p image=%d\n",
                    entry, (unsigned long)tid, real_caller, is_img);
            fflush(stderr);
        }
        return 1;
    }
    return 0;
}

static NTSTATUS NTAPI guard_suspend_thread(HANDLE thread, PULONG prev_count) {
    if (deny_own_thread_tamper(thread, __builtin_return_address(0), "NtSuspendThread")) return DLL_ACCESS_DENIED;
    return original_suspend_thread(thread, prev_count);
}

static NTSTATUS NTAPI guard_terminate_thread(HANDLE thread, NTSTATUS exit_status) {
    if (deny_own_thread_tamper(thread, __builtin_return_address(0), "NtTerminateThread")) return DLL_ACCESS_DENIED;
    return original_terminate_thread(thread, exit_status);
}

static NTSTATUS NTAPI guard_suspend_process(HANDLE process) {
    if (own_process_handle(process)) {
        MEMORY_BASIC_INFORMATION mbi;
        void *caller = __builtin_return_address(0);
        if (!VirtualQuery(caller, &mbi, sizeof(mbi)) || mbi.Type != MEM_IMAGE || mbi.AllocationBase != code_owner) {
            note_denied_load();
            if (InterlockedIncrement(&ntdll_extra_blocks) <= 24) {
                fprintf(stderr, "[reinforce2] NtSuspendProcess on own process denied caller=%p\n", caller);
                fflush(stderr);
            }
            return DLL_ACCESS_DENIED;
        }
    }
    return original_suspend_process(process);
}

static NTSTATUS NTAPI guard_set_info_process(HANDLE process, ULONG info_class, PVOID info, ULONG info_len) {
    if (own_process_handle(process) && info_class == 0x28  ) {
        if (!nirvana_is_own_install_call()) {
            note_denied_load();
            if (InterlockedIncrement(&ntdll_extra_blocks) <= 24) {
                fprintf(stderr, "[reinforce2] External modification of ProcessInstrumentationCallback denied caller=%p\n",
                        __builtin_return_address(0));
                fflush(stderr);
            }
            return DLL_ACCESS_DENIED;
        }
    }
    return original_set_info_process(process, info_class, info, info_len);
}

static PVOID NTAPI guard_add_veh(ULONG first, PVECTORED_EXCEPTION_HANDLER handler) {
    if (!(release_flags & TRANSCEN_WEAK_DLL) && handler && !allowed_thread_entry((void *)handler)) {
        note_denied_load();
        if (InterlockedIncrement(&ntdll_extra_blocks) <= 24) {
            fprintf(stderr, "[reinforce2] Untrusted VectoredExceptionHandler denied handler=%p\n", (void *)handler);
            fflush(stderr);
        }
        return NULL;
    }
    return original_add_veh(first, handler);
}

static PVOID NTAPI guard_add_vch(ULONG first, PVECTORED_EXCEPTION_HANDLER handler) {
    if (!(release_flags & TRANSCEN_WEAK_DLL) && handler && !allowed_thread_entry((void *)handler)) {
        note_denied_load();
        if (InterlockedIncrement(&ntdll_extra_blocks) <= 24) {
            fprintf(stderr, "[reinforce2] Untrusted VectoredContinueHandler denied handler=%p\n", (void *)handler);
            fflush(stderr);
        }
        return NULL;
    }
    return original_add_vch(first, handler);
}

static NTSTATUS NTAPI guard_tp_alloc_work(PVOID *out, PVOID cb, PVOID ctx, PVOID env) {
    if (!(release_flags & TRANSCEN_ALLOW_THREADS) && cb && !allowed_thread_entry(cb)) {
        note_denied_load();
        if (InterlockedIncrement(&ntdll_extra_blocks) <= 24) {
            fprintf(stderr, "[reinforce2] Untrusted TpAllocWork callback denied cb=%p\n", cb);
            fflush(stderr);
        }
        return DLL_ACCESS_DENIED;
    }
    return original_tp_alloc_work(out, cb, ctx, env);
}

static NTSTATUS NTAPI guard_tp_alloc_timer(PVOID *out, PVOID cb, PVOID ctx, PVOID env) {
    if (!(release_flags & TRANSCEN_ALLOW_THREADS) && cb && !allowed_thread_entry(cb)) {
        note_denied_load();
        if (InterlockedIncrement(&ntdll_extra_blocks) <= 24) {
            fprintf(stderr, "[reinforce2] Untrusted TpAllocTimer callback denied cb=%p\n", cb);
            fflush(stderr);
        }
        return DLL_ACCESS_DENIED;
    }
    return original_tp_alloc_timer(out, cb, ctx, env);
}

static NTSTATUS NTAPI guard_tp_alloc_wait(PVOID *out, PVOID cb, PVOID ctx, PVOID env) {
    if (!(release_flags & TRANSCEN_ALLOW_THREADS) && cb && !allowed_thread_entry(cb)) {
        note_denied_load();
        if (InterlockedIncrement(&ntdll_extra_blocks) <= 24) {
            fprintf(stderr, "[reinforce2] Untrusted TpAllocWait callback denied cb=%p\n", cb);
            fflush(stderr);
        }
        return DLL_ACCESS_DENIED;
    }
    return original_tp_alloc_wait(out, cb, ctx, env);
}

static NTSTATUS NTAPI guard_ldr_get_proc_caller(PVOID dll_handle, PANSI_STRING proc_name,
        ULONG ordinal, PVOID *out_addr, ULONG flags, PVOID caller_hint) {
    if (!(release_flags & TRANSCEN_WEAK_DLL)
            && ((HMODULE)dll_handle == code_jvm || (HMODULE)dll_handle == code_ntdll
                || (HMODULE)dll_handle == code_kernel || (HMODULE)dll_handle == code_base)
            && proc_name && proc_name->Buffer && proc_name->Length > 0 && proc_name->Length < 128) {
        char name_buf[128];
        memcpy(name_buf, proc_name->Buffer, proc_name->Length);
        name_buf[proc_name->Length] = '\0';
        if (deny_symbol_resolution((HMODULE)dll_handle, name_buf, __builtin_return_address(0), "LdrGetProcedureAddressForCaller")) {
            if (out_addr) *out_addr = NULL;
            return DLL_ACCESS_DENIED;
        }
    }
    return original_ldr_get_proc_caller(dll_handle, proc_name, ordinal, out_addr, flags, caller_hint);
}

static void remove_ntdll_hardening_guards(void) {
    for (size_t i = 0; i < ARRAYSIZE(ntdll_extra_targets); i++) {
        if (ntdll_extra_targets[i]) {
            MH_RemoveHook(ntdll_extra_targets[i]);
            ntdll_extra_targets[i] = NULL;
        }
    }
}

static void install_ntdll_hardening_guards(HMODULE ntdll) {
    if (!ntdll) return;
    int installed = 0;
    if (exec_guard_tls != TLS_OUT_OF_INDEXES) TlsSetValue(exec_guard_tls, (void *)1);
    if (proc_guard_tls != TLS_OUT_OF_INDEXES) TlsSetValue(proc_guard_tls, (void *)1);
    installed += install_single_optional_hook((void *)GetProcAddress(ntdll, "NtCreateSectionEx"), (void *)guard_create_section_ex, (void **)&original_create_section_ex, &ntdll_extra_targets[0]);
    installed += install_single_optional_hook((void *)GetProcAddress(ntdll, "NtOpenSection"), (void *)guard_open_section, (void **)&original_open_section, &ntdll_extra_targets[1]);
    installed += install_single_optional_hook((void *)GetProcAddress(ntdll, "RtlCreateHeap"), (void *)guard_rtl_create_heap, (void **)&original_rtl_create_heap, &ntdll_extra_targets[2]);
    installed += install_single_optional_hook((void *)GetProcAddress(ntdll, "NtCreateThread"), (void *)guard_nt_create_thread_legacy, (void **)&original_nt_create_thread, &ntdll_extra_targets[3]);
    installed += install_single_optional_hook((void *)GetProcAddress(ntdll, "NtQueueApcThreadEx"), (void *)guard_queue_apc_ex, (void **)&original_queue_apc_ex, &ntdll_extra_targets[4]);
    installed += install_single_optional_hook((void *)GetProcAddress(ntdll, "NtSetContextThread"), (void *)guard_set_context_thread, (void **)&original_set_context_thread, &ntdll_extra_targets[5]);
    installed += install_single_optional_hook((void *)GetProcAddress(ntdll, "NtSuspendThread"), (void *)guard_suspend_thread, (void **)&original_suspend_thread, &ntdll_extra_targets[6]);
    installed += install_single_optional_hook((void *)GetProcAddress(ntdll, "NtTerminateThread"), (void *)guard_terminate_thread, (void **)&original_terminate_thread, &ntdll_extra_targets[7]);
    installed += install_single_optional_hook((void *)GetProcAddress(ntdll, "NtSuspendProcess"), (void *)guard_suspend_process, (void **)&original_suspend_process, &ntdll_extra_targets[8]);
    installed += install_single_optional_hook((void *)GetProcAddress(ntdll, "NtSetInformationProcess"), (void *)guard_set_info_process, (void **)&original_set_info_process, &ntdll_extra_targets[9]);
    installed += install_single_optional_hook((void *)GetProcAddress(ntdll, "RtlAddVectoredExceptionHandler"), (void *)guard_add_veh, (void **)&original_add_veh, &ntdll_extra_targets[10]);
    installed += install_single_optional_hook((void *)GetProcAddress(ntdll, "RtlAddVectoredContinueHandler"), (void *)guard_add_vch, (void **)&original_add_vch, &ntdll_extra_targets[11]);
    installed += install_single_optional_hook((void *)GetProcAddress(ntdll, "TpAllocWork"), (void *)guard_tp_alloc_work, (void **)&original_tp_alloc_work, &ntdll_extra_targets[12]);
    installed += install_single_optional_hook((void *)GetProcAddress(ntdll, "TpAllocTimer"), (void *)guard_tp_alloc_timer, (void **)&original_tp_alloc_timer, &ntdll_extra_targets[13]);
    installed += install_single_optional_hook((void *)GetProcAddress(ntdll, "TpAllocWait"), (void *)guard_tp_alloc_wait, (void **)&original_tp_alloc_wait, &ntdll_extra_targets[14]);
    installed += install_single_optional_hook((void *)GetProcAddress(ntdll, "LdrGetProcedureAddressForCaller"), (void *)guard_ldr_get_proc_caller, (void **)&original_ldr_get_proc_caller, &ntdll_extra_targets[15]);
    if (proc_guard_tls != TLS_OUT_OF_INDEXES) TlsSetValue(proc_guard_tls, NULL);
    if (exec_guard_tls != TLS_OUT_OF_INDEXES) TlsSetValue(exec_guard_tls, NULL);
    fprintf(stderr, "[reinforce2] Extended Fail-Closed ntdll hardening ready (%d/16 hooks active)\n", installed);
    fflush(stderr);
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

int reinforce2_ensure_sha256(void) {
    if (restart_spawn_tls == TLS_OUT_OF_INDEXES) restart_spawn_tls = TlsAlloc();
    if (restart_spawn_tls == TLS_OUT_OF_INDEXES) return 0;
    if (!sha256 && BCryptOpenAlgorithmProvider(&sha256, BCRYPT_SHA256_ALGORITHM, NULL, 0) < 0) {
        sha256 = NULL;
        return 0;
    }
    if (!self_digest_ready) {
        HMODULE own_module = NULL;
        wchar_t *own_path = HeapAlloc(GetProcessHeap(), 0, 32768 * sizeof(wchar_t));
        if (!own_path || !GetModuleHandleExW(
                GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
                (LPCWSTR)(uintptr_t)&reinforce2_ensure_sha256, &own_module)) {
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
    }
    return 1;
}

int reinforce2_install(const struct jvmtiInterface_1_ *api,
        int (*owns_environment)(jvmtiEnv *),int (*authorize_origin)(void)) {
    void *relinquish = (void *)api->RelinquishCapabilities;
    HMODULE ntdll = GetModuleHandleW(L"ntdll.dll");
    void *loader = ntdll ? (void *)GetProcAddress(ntdll, "LdrLoadDll") : NULL;
    void *section = ntdll ? (void *)GetProcAddress(ntdll, "NtCreateSection") : NULL;
    is_owned = owns_environment;
    authorize_java_origin=authorize_origin;
    if (denied_load_tls == TLS_OUT_OF_INDEXES) denied_load_tls = TlsAlloc();
    if (restart_spawn_tls == TLS_OUT_OF_INDEXES) restart_spawn_tls = TlsAlloc();
    if (uiaccess_spawn_tls == TLS_OUT_OF_INDEXES) uiaccess_spawn_tls = TlsAlloc();
    if (auto_trust_tls == TLS_OUT_OF_INDEXES) auto_trust_tls = TlsAlloc();
    if (exec_guard_tls == TLS_OUT_OF_INDEXES) exec_guard_tls = TlsAlloc();
    if (proc_guard_tls == TLS_OUT_OF_INDEXES) proc_guard_tls = TlsAlloc();
    if (denied_load_tls == TLS_OUT_OF_INDEXES || restart_spawn_tls == TLS_OUT_OF_INDEXES ||
            uiaccess_spawn_tls == TLS_OUT_OF_INDEXES || auto_trust_tls == TLS_OUT_OF_INDEXES ||
            exec_guard_tls == TLS_OUT_OF_INDEXES || proc_guard_tls == TLS_OUT_OF_INDEXES) return 0;
    if (!loader || !section || !reinforce2_ensure_sha256())
        return 0;
    HMODULE own_module = NULL;
    if (!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS | GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
            (LPCWSTR)(uintptr_t)&reinforce2_install, &own_module)) {
        return 0;
    }

    init_auto_trust();

    MH_STATUS status = install_page_guards(own_module);
    if(status==MH_OK)status=install_window_guards();
    if(status==MH_OK&&!(release_flags&TRANSCEN_ALLOW_THREADS))status=install_thread_guard(ntdll);
    if(status==MH_OK)status=install_process_guard(ntdll);
    if(status==MH_OK)status=install_exit_guards(ntdll);
    if(status==MH_OK)status=MH_CreateHook(relinquish, (void *)guard_relinquish, (void **)&original_relinquish);
    if(!(release_flags&TRANSCEN_WEAK_DLL)){
        if (status == MH_OK) status = MH_CreateHook(loader, (void *)guard_load_dll, (void **)&original_load_dll);
        if (status == MH_OK) status = MH_CreateHook(section, (void *)guard_create_section, (void **)&original_create_section);
        if (status == MH_OK) status = MH_EnableHook(loader);
        if (status == MH_OK) status = MH_EnableHook(section);
    }
    if (status == MH_OK) status = MH_EnableHook(relinquish);
    if (status != MH_OK) {
        remove_exit_guards();
        remove_window_guards();
        if(thread_hook){MH_RemoveHook(thread_hook);thread_hook=NULL;}
        if(apc_hook){MH_RemoveHook(apc_hook);apc_hook=NULL;}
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
    install_ntdll_hardening_guards(ntdll);
    if (!(release_flags & TRANSCEN_WEAK_DLL)) {
        reinforce2_blind_hotspot_sa(code_jvm, original_get_proc_address ? original_get_proc_address : GetProcAddress);
        set_info_process_fn raw_sip = original_set_info_process
                ? original_set_info_process
                : (set_info_process_fn)(void *)GetProcAddress(ntdll, "NtSetInformationProcess");
        nirvana_install(own_module, ntdll, code_base, code_kernel, code_jvm,
                reinforce2_is_trusted_native_code, reinforce2_note_denied_load, raw_sip);
    }
    if(release_flags&TRANSCEN_WEAK_DLL)fprintf(stderr,"[transcen-config] Reinforcement DLL loading and PE-byte interception explicitly disabled; inner System.load policy unchanged\n");
    else fprintf(stderr, "[reinforce2] JVMTI capability guard ready, DLL allow entries=%zu plus own image and %zu explicit config hashes, autoDLLsWhitelist=%d; unknown images denied\n", ARRAYSIZE(allowed_image_digests),additional_digest_count,(release_flags&TRANSCEN_AUTO_DLL_WHITELIST)?1:0);
    return 1;
}

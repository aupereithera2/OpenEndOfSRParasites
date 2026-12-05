#include <windows.h>
#include <jni.h>
#include <jvmti.h>
#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include <stdint.h>
#include "MinHook.h"
#include "reinforce2.h"
#include "transcen_authority.h"
#include "sealed_authority.h"
#include "transcen_jvmti_fortress.h"
#ifdef HAVE_OUTER_SYMBOLS
#include "outer_symbols.h"
#endif
#ifndef TRANSCEN_BOOT_CLASS
#define TRANSCEN_BOOT_CLASS "transcen/boot/ReinforcedBoot"
#define TRANSCEN_BOOT_SIG "Ltranscen/boot/ReinforcedBoot;"
#define TRANSCEN_BOOT_START "start"
#define TRANSCEN_BOOT_HANDSHAKE "nativeHandshake"
#define TRANSCEN_LAUNCHER_CLASS "transcen/boot/TranscenJarLauncher"
#define TRANSCEN_LAUNCHER_SIG "Ltranscen/boot/TranscenJarLauncher;"
#define TRANSCEN_LAUNCHER_PREPARE "nativePrepareLaunch"
#endif
#ifndef TRANSCEN_TRAMPOLINE_SIG
#define TRANSCEN_TRAMPOLINE_SIG "Ltranscen/boot/JarEntryTrampoline;"
#endif

static jvmtiEnv *ti;
static struct jvmtiInterface_1_ transcen_api;
static unsigned char transcen_retransform_entry[16];
static JavaVM *transcen_vm;
static jvmtiEnv *volatile transcen_pending_ti;
static jvmtiEnv *transcen_linkage_ti;
static volatile LONG transcen_primary_cflh_retired;
static jvmtiEnv *transcen_get_linkage_env_cb(void){return transcen_linkage_ti;}
static jvmtiEnv *transcen_get_pending_env_cb(void){return transcen_pending_ti;}
static int transcen_is_primary_cflh_retired_cb(void){
    return transcen_linkage_ti!=NULL || InterlockedCompareExchange(&transcen_primary_cflh_retired,0,0)!=0;
}
static jvmtiError (JNICALL *transcen_dispose_original)(jvmtiEnv *);
static jvmtiError (JNICALL *transcen_callbacks_original)(jvmtiEnv *,const jvmtiEventCallbacks *,jint);
static jvmtiError (JNICALL *transcen_mode_original)(jvmtiEnv *,jvmtiEventMode,jvmtiEvent,jthread,...);
static volatile LONG transcen_callbacks_reported,transcen_mode_reported;
static volatile LONG transcen_disposal_reported;
static jvmtiError JNICALL transcen_dispose_guard(jvmtiEnv *candidate){
    void *ret = __builtin_return_address(0);
    if(!fortress_is_exec_caller_allowed(ret)){
        fortress_log_jvmti_exec_denied("DisposeEnvironment", candidate, ret);
        return JVMTI_ERROR_ACCESS_DENIED;
    }
    if(candidate==ti||candidate==transcen_linkage_ti||candidate==transcen_pending_ti){
        if(InterlockedCompareExchange(&transcen_disposal_reported,1,0)==0)
            fprintf(stderr,"[transcen-main] Foreign disposal of own JVMTI environment blocked\n");
        return JVMTI_ERROR_ACCESS_DENIED;
    }
    return transcen_dispose_original(candidate);
}
static jint (JNICALL *transcen_get_env)(JavaVM *,void **,jint);
static jint JNICALL transcen_get_env_trusted(JavaVM *vm,void **penv,jint version){
    return fortress_call_clean_get_env(vm,penv,version);
}
static jclass layer;
static jobject layer_module;
static jobject transcen_boot_loader;
static jobject transcen_platform_loader;
static jclass transcen_controller;
static jmethodID transcen_control_method;
static jmethodID transcen_operation_method;
static jmethodID transcen_foreign_method;
static volatile LONG transcen_return_flag;
static volatile LONG transcen_started;
static volatile LONG transcen_loaded;
static volatile LONG transcen_ready;
static unsigned char transcen_boot_self_digest[32];
static int transcen_boot_self_digest_ready;
static void transcen_throw(JNIEnv *env,const char *type,const char *message);
static int transcen_permit(JNIEnv *env){return transcen_controller&&transcen_control_method&&(*env)->CallStaticBooleanMethod(env,transcen_controller,transcen_control_method)&&!(*env)->ExceptionCheck(env);}
static int transcen_native_origin(void){
    JNIEnv *env=NULL;
    if(!transcen_get_env||transcen_get_env(transcen_vm,(void **)&env,JNI_VERSION_1_8)!=JNI_OK||!env||(*env)->ExceptionCheck(env))return 0;
    return transcen_controller&&transcen_operation_method
            &&(*env)->CallStaticBooleanMethod(env,transcen_controller,transcen_operation_method)
            &&!(*env)->ExceptionCheck(env);
}
static void JNICALL transcen_publish_return(JNIEnv *env,jclass self,jboolean active){
    (void)self;
    if(!transcen_permit(env)){
        transcen_throw(env,"java/lang/SecurityException","Foreign return policy publication");
        return;
    }
    InterlockedExchange(&transcen_return_flag,active?1:0);
}
static jboolean JNICALL transcen_global_return(JNIEnv *env,jclass self,jclass caller){
    (void)self;
    if(!caller||!InterlockedCompareExchange(&transcen_return_flag,0,0))return JNI_FALSE;
    return (*env)->CallStaticBooleanMethod(env,transcen_controller,transcen_foreign_method,caller);
}
static jboolean JNICALL transcen_suppress_replacement(JNIEnv *env,jclass self){
    (void)env;(void)self;
    return InterlockedCompareExchange(&transcen_return_flag,0,0)?JNI_TRUE:JNI_FALSE;
}
static jmethodID transform, transform_hidden, transform_early_process, transform_early_thread, transform_early_unsafe, transform_early_exit, transform_early_instrumentation, transform_early_collections;
static jmethodID transform_deferred,prepared_deferred;
static jmethodID capture_hidden,generated_runtime;
static jmethodID transcen_mirror_klass;
static jmethodID fallback_original_bytes, class_get_pd;
static DWORD tls = TLS_OUT_OF_INDEXES;
static DWORD transcen_retransform_tls = TLS_OUT_OF_INDEXES;
typedef struct transcen_transform_request {
    jvmtiEnv *environment;
    jint callbacks;
    jint count;
    jclass *classes;
    unsigned char *seen;
    struct transcen_transform_request *next;
} transcen_transform_request;
static SRWLOCK transcen_request_lock=SRWLOCK_INIT;
static transcen_transform_request *transcen_requests;
static void transcen_record_callback(jvmtiEnv *environment,JNIEnv *env,jclass redef){
    transcen_transform_request *request=TlsGetValue(transcen_retransform_tls);
    if(!redef)return;
    AcquireSRWLockExclusive(&transcen_request_lock);
    for(transcen_transform_request *pending=transcen_requests;pending;pending=pending->next){
        if(pending->environment!=environment)continue;
        for(jint index=0;index<pending->count;index++){
            if(pending->seen[index]||!(*env)->IsSameObject(env,redef,pending->classes[index]))continue;
            pending->seen[index]=1;
            pending->callbacks++;
            if(request!=pending)fprintf(stderr,"[transcen-main] Verified class callback delivered outside requesting thread\n");
            break;
        }
    }
    ReleaseSRWLockExclusive(&transcen_request_lock);
}
static const ULONG_PTR transcen_capture_context=2;
typedef struct {uint64_t most,least;int used;} transcen_fact;
static transcen_fact *transcen_facts;
static size_t transcen_capacity,transcen_count;
static uint64_t transcen_salt;
static SRWLOCK transcen_fact_lock=SRWLOCK_INIT;
static jfieldID transcen_uuid_most,transcen_uuid_least;
static jmethodID transcen_bound_ids[80];
static void *transcen_bound_addresses[80];
static volatile LONG transcen_bound_count;
#include "transcen_vtable.h"
#include "death_overlay.h"
#include "transcen_window_guard.h"
static void JNICALL transcen_native_window_guard(JNIEnv *env,jclass self,jlong owner_window,jboolean active){
    (void)self;
    if(!transcen_permit(env)){
        transcen_throw(env,"java/lang/SecurityException","Foreign window guard control");
        return;
    }
    transcen_window_guard_set((HWND)(intptr_t)owner_window,active?1:0);
}
static void JNICALL transcen_native_death_window(JNIEnv *env,jclass self,jlong owner_window){
    (void)self;
    if(!transcen_permit(env)){
        transcen_throw(env,"java/lang/SecurityException","Foreign death overlay window binding");
        return;
    }
    transcen_death_overlay_bind_window((HWND)(intptr_t)owner_window);
}
static void JNICALL transcen_native_death_overlay(JNIEnv *env,jclass self,jlong owner_window,jboolean active){
    (void)self;
    if(!transcen_permit(env)){
        transcen_throw(env,"java/lang/SecurityException","Foreign death overlay control");
        return;
    }
    if(!active&&!transcen_native_origin()){
        transcen_throw(env,"java/lang/SecurityException","Foreign death overlay dismissal");
        return;
    }
    transcen_death_overlay_set((HWND)(intptr_t)owner_window,active?1:0);
}
static void JNICALL transcen_native_death_release_cursor(JNIEnv *env,jclass self,jlong owner_window){
    (void)self;
    if(!transcen_permit(env)){
        transcen_throw(env,"java/lang/SecurityException","Foreign death cursor release");
        return;
    }
    transcen_death_release_cursor((HWND)(intptr_t)owner_window,1);
}
static wchar_t *transcen_copy_jstring_wide(JNIEnv *env,jstring value,size_t max_chars){
    if(!value)return NULL;
    jsize length=(*env)->GetStringLength(env,value);
    if(length<0||(size_t)length>max_chars)return NULL;
    wchar_t *out=HeapAlloc(GetProcessHeap(),0,((size_t)length+1)*sizeof(wchar_t));
    if(!out)return NULL;
    if(length>0)(*env)->GetStringRegion(env,value,0,length,(jchar *)out);
    out[length]=L'\0';
    if((*env)->ExceptionCheck(env)||wmemchr(out,L'\0',(size_t)length)){
        HeapFree(GetProcessHeap(),0,out);
        return NULL;
    }
    return out;
}
#include "uiaccess_host.h"
static void JNICALL transcen_native_seal_restart_window(JNIEnv *env,jclass self){
    (void)self;
    if(!transcen_permit(env)){
        transcen_throw(env,"java/lang/SecurityException","Foreign restart window seal");
        return;
    }
    reinforce2_seal_restart_window();
}
static void JNICALL transcen_native_restart_java_scope(JNIEnv *env,jclass self,jboolean enter){
    (void)self;
    if(!transcen_permit(env)){
        transcen_throw(env,"java/lang/SecurityException","Foreign restart spawn scope");
        return;
    }
    reinforce2_restart_java_spawn_scope(enter?1:0);
}
static jboolean JNICALL transcen_native_restart_spawn(JNIEnv *env,jclass self,
        jstring executable,jstring arg_file,jstring working_dir,jobjectArray env_entries,jintArray result){
    (void)self;
    if(!transcen_permit(env)){
        transcen_throw(env,"java/lang/SecurityException","Foreign restart process spawn");
        return JNI_FALSE;
    }
    if(!executable||!arg_file||!env_entries)return JNI_FALSE;
    wchar_t *exe=transcen_copy_jstring_wide(env,executable,32760);
    wchar_t *arg=transcen_copy_jstring_wide(env,arg_file,32760);
    wchar_t *dir=working_dir?transcen_copy_jstring_wide(env,working_dir,32760):NULL;
    wchar_t *env_block=NULL;
    jboolean ok=JNI_FALSE;
    if(!exe||!arg||(working_dir&&!dir))goto done;

    jsize count=(*env)->GetArrayLength(env,env_entries);
    if(count<=0||count>4096)goto done;
    size_t total_chars=1;
    for(jsize i=0;i<count;i++){
        jstring item=(jstring)(*env)->GetObjectArrayElement(env,env_entries,i);
        if(!item||(*env)->ExceptionCheck(env))goto done;
        jsize item_len=(*env)->GetStringLength(env,item);
        (*env)->DeleteLocalRef(env,item);
        if(item_len<=0||item_len>32760||total_chars+(size_t)item_len+1>1048576)goto done;
        total_chars+=(size_t)item_len+1;
    }
    env_block=HeapAlloc(GetProcessHeap(),0,(total_chars+1)*sizeof(wchar_t));
    if(!env_block)goto done;
    size_t offset=0;
    for(jsize i=0;i<count;i++){
        jstring item=(jstring)(*env)->GetObjectArrayElement(env,env_entries,i);
        if(!item||(*env)->ExceptionCheck(env))goto done;
        jsize item_len=(*env)->GetStringLength(env,item);
        (*env)->GetStringRegion(env,item,0,item_len,(jchar *)(env_block+offset));
        (*env)->DeleteLocalRef(env,item);
        if((*env)->ExceptionCheck(env)||wmemchr(env_block+offset,L'\0',(size_t)item_len))goto done;
        env_block[offset+(size_t)item_len]=L'\0';
        offset+=(size_t)item_len+1;
    }
    env_block[offset++]=L'\0';

    DWORD pid=0,exit_code=0;
    if(reinforce2_restart_spawn_native(exe,arg,dir,env_block,offset,&pid,&exit_code)){
        if(result&&(*env)->GetArrayLength(env,result)>=2){
            jint out[2]={(jint)pid,(jint)exit_code};
            (*env)->SetIntArrayRegion(env,result,0,2,out);
        }
        ok=JNI_TRUE;
    }
done:
    if(env_block)HeapFree(GetProcessHeap(),0,env_block);
    if(dir)HeapFree(GetProcessHeap(),0,dir);
    if(arg)HeapFree(GetProcessHeap(),0,arg);
    if(exe)HeapFree(GetProcessHeap(),0,exe);
    return ok;
}
static void JNICALL transcen_native_restart_exit(JNIEnv *env,jclass self,jint exit_code){
    (void)self;
    if(!transcen_permit(env)){
        transcen_throw(env,"java/lang/SecurityException","Foreign restart termination");
        return;
    }
    reinforce2_restart_terminate_self((int)exit_code);
}
static void JNICALL transcen_native_tamper_terminate(JNIEnv *env,jclass self,jint exit_code){
    (void)self;
    if(!transcen_permit(env)){
        transcen_throw(env,"java/lang/SecurityException","Foreign integrity termination");
        return;
    }
    reinforce2_tamper_terminate_self((int)exit_code);
}
static jobjectArray JNICALL transcen_native_command_line(JNIEnv *env,jclass self){
    (void)self;
    if(!transcen_permit(env)){
        transcen_throw(env,"java/lang/SecurityException","Foreign command-line read");
        return NULL;
    }
    return reinforce2_command_line_argv(env);
}
static jstring JNICALL transcen_native_restart_proof(JNIEnv *env,jclass self){
    (void)self;
    if(!transcen_permit(env)){
        transcen_throw(env,"java/lang/SecurityException","Foreign restart proof request");
        return NULL;
    }
    return reinforce2_build_restart_proof(env);
}
static jboolean JNICALL transcen_native_verified_restart(JNIEnv *env,jclass self){
    (void)self;
    if(!transcen_permit(env)){
        transcen_throw(env,"java/lang/SecurityException","Foreign restart verification read");
        return JNI_FALSE;
    }
    return reinforce2_verify_restarted_child()?JNI_TRUE:JNI_FALSE;
}
#define TRANSCEN_SHM_MAGIC 0x54524334u
#define TRANSCEN_SHM_VERSION 1u
typedef struct {
    uint32_t magic;
    uint32_t version;
    int32_t flags;
    uint32_t digest_count;
    uint32_t path_count;
    uint32_t runtime_jar_chars;
    uint32_t total_size;
} transcen_shm_header;
static volatile LONG transcen_agent_bootstrapped;
static volatile LONG transcen_agent_service_wired;
static wchar_t *transcen_runtime_jar_w;
static HANDLE transcen_child_shm_handle;
static void transcen_remember_runtime_jar_utf8(const char *utf8_path){
    if(!utf8_path||!utf8_path[0])return;
    int wlen=MultiByteToWideChar(CP_UTF8,0,utf8_path,-1,NULL,0);
    if(wlen<=1||wlen>32760)return;
    wchar_t *copy=HeapAlloc(GetProcessHeap(),0,(size_t)wlen*sizeof(wchar_t));
    if(!copy)return;
    if(MultiByteToWideChar(CP_UTF8,0,utf8_path,-1,copy,wlen)<=0){HeapFree(GetProcessHeap(),0,copy);return;}
    wchar_t *prev=transcen_runtime_jar_w;
    transcen_runtime_jar_w=copy;
    if(prev)HeapFree(GetProcessHeap(),0,prev);
}
static jobjectArray transcen_build_agent_shm_ex(JNIEnv *env,int include_proof,const wchar_t *jar_w,
        int cfg_flags,const unsigned char *digests,size_t digest_count,
        const wchar_t *const *paths,size_t path_count){
    if(!jar_w||!jar_w[0])return NULL;
    HMODULE self_module=NULL;
    if(!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS|GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
            (LPCWSTR)(const void *)&transcen_build_agent_shm_ex,&self_module)||!self_module)return NULL;
    wchar_t *dll_path=HeapAlloc(GetProcessHeap(),0,32768*sizeof(wchar_t));
    if(!dll_path)return NULL;
    DWORD dll_len=GetModuleFileNameW(self_module,dll_path,32768);
    if(!dll_len||dll_len>=32768){HeapFree(GetProcessHeap(),0,dll_path);return NULL;}

    size_t jar_chars=wcslen(jar_w);
    size_t total=sizeof(transcen_shm_header)+(jar_chars+1)*sizeof(wchar_t)+digest_count*32;
    for(size_t i=0;i<path_count;i++){
        size_t plen=paths[i]?wcslen(paths[i]):0;
        total+=sizeof(uint32_t)+(plen+1)*sizeof(wchar_t);
    }
    if(total>4*1024*1024){HeapFree(GetProcessHeap(),0,dll_path);return NULL;}

    LARGE_INTEGER qpc;QueryPerformanceCounter(&qpc);
    wchar_t shm_name[128];
    swprintf(shm_name,ARRAYSIZE(shm_name),L"Local\\transcen-boot-%lu-%016llx",
            GetCurrentProcessId(),(unsigned long long)(qpc.QuadPart^transcen_salt));
    HANDLE mapping=CreateFileMappingW(INVALID_HANDLE_VALUE,NULL,PAGE_READWRITE,0,(DWORD)total,shm_name);
    if(!mapping){HeapFree(GetProcessHeap(),0,dll_path);return NULL;}
    unsigned char *view=(unsigned char *)MapViewOfFile(mapping,FILE_MAP_WRITE,0,0,total);
    if(!view){CloseHandle(mapping);HeapFree(GetProcessHeap(),0,dll_path);return NULL;}

    transcen_shm_header hdr;
    hdr.magic=TRANSCEN_SHM_MAGIC;
    hdr.version=TRANSCEN_SHM_VERSION;
    hdr.flags=cfg_flags;
    hdr.digest_count=(uint32_t)digest_count;
    hdr.path_count=(uint32_t)path_count;
    hdr.runtime_jar_chars=(uint32_t)jar_chars;
    hdr.total_size=(uint32_t)total;
    unsigned char *cursor=view;
    memcpy(cursor,&hdr,sizeof(hdr));cursor+=sizeof(hdr);
    memcpy(cursor,jar_w,(jar_chars+1)*sizeof(wchar_t));cursor+=(jar_chars+1)*sizeof(wchar_t);
    if(digest_count&&digests){memcpy(cursor,digests,digest_count*32);cursor+=digest_count*32;}
    for(size_t i=0;i<path_count;i++){
        uint32_t plen=paths[i]?(uint32_t)wcslen(paths[i]):0u;
        memcpy(cursor,&plen,sizeof(plen));cursor+=sizeof(plen);
        if(plen){memcpy(cursor,paths[i],plen*sizeof(wchar_t));cursor+=plen*sizeof(wchar_t);}
        wchar_t nul=L'\0';memcpy(cursor,&nul,sizeof(nul));cursor+=sizeof(nul);
    }
    UnmapViewOfFile(view);
    if(transcen_child_shm_handle)CloseHandle(transcen_child_shm_handle);
    transcen_child_shm_handle=mapping;

    wchar_t token[160];
    swprintf(token,ARRAYSIZE(token),L"shm:%ls",shm_name);
    jclass str_cls=(*env)->FindClass(env,"java/lang/String");
    jobjectArray out=str_cls?(*env)->NewObjectArray(env,include_proof?3:2,str_cls,NULL):NULL;
    if(out){
        jstring s0=(*env)->NewString(env,(const jchar *)dll_path,(jsize)dll_len);
        jstring s1=(*env)->NewString(env,(const jchar *)token,(jsize)wcslen(token));
        if(s0){(*env)->SetObjectArrayElement(env,out,0,s0);(*env)->DeleteLocalRef(env,s0);}
        if(s1){(*env)->SetObjectArrayElement(env,out,1,s1);(*env)->DeleteLocalRef(env,s1);}
        if(include_proof){
            jstring s2=reinforce2_build_restart_proof(env);
            if(s2){(*env)->SetObjectArrayElement(env,out,2,s2);(*env)->DeleteLocalRef(env,s2);}
        }
    }
    if(str_cls)(*env)->DeleteLocalRef(env,str_cls);
    HeapFree(GetProcessHeap(),0,dll_path);
    return out;
}
static jobjectArray JNICALL transcen_native_prepare_agent_restart(JNIEnv *env,jclass self){
    (void)self;
    if(!transcen_permit(env)){
        transcen_throw(env,"java/lang/SecurityException","Foreign restart agent preparation");
        return NULL;
    }
    const unsigned char *digests=NULL;size_t digest_count=0;
    const wchar_t *const *paths=NULL;size_t path_count=0;
    reinforce2_get_additional_config(&digests,&digest_count,&paths,&path_count);
    return transcen_build_agent_shm_ex(env,0,transcen_runtime_jar_w,
            reinforce2_configuration_flags(),digests,digest_count,paths,path_count);
}
static int transcen_verify_standalone_jar_launcher(JNIEnv *env){
    if(InterlockedCompareExchange(&transcen_started,0,0)!=0
            ||InterlockedCompareExchange(&transcen_agent_bootstrapped,0,0)!=0
            ||!ti)return 0;

    jvmtiFrameInfo frames[16];
    jint count=0;
    if(transcen_api.GetStackTrace(ti,NULL,0,16,frames,&count)!=JVMTI_ERROR_NONE||count<2||count>14)return 0;
    for(jint i=0;i<count;i++){
        jclass declaring=NULL;
        if(transcen_api.GetMethodDeclaringClass(ti,frames[i].method,&declaring)!=JVMTI_ERROR_NONE||!declaring)return 0;
        char *sig=NULL;
        int ok=(transcen_api.GetClassSignature(ti,declaring,&sig,NULL)==JVMTI_ERROR_NONE&&sig
                &&(strcmp(sig,TRANSCEN_LAUNCHER_SIG)==0
                   ||(i==count-1&&strcmp(sig,TRANSCEN_TRAMPOLINE_SIG)==0)));
        if(sig)transcen_api.Deallocate(ti,(unsigned char *)sig);
        (*env)->DeleteLocalRef(env,declaring);
        if(!ok)return 0;
        if(i==count-1){
            char *mname=NULL,*mdesc=NULL;
            int root_ok=(transcen_api.GetMethodName(ti,frames[i].method,&mname,&mdesc,NULL)==JVMTI_ERROR_NONE
                    &&mname&&mdesc&&strcmp(mname,"main")==0&&strcmp(mdesc,"([Ljava/lang/String;)V")==0);
            if(mname)transcen_api.Deallocate(ti,(unsigned char *)mname);
            if(mdesc)transcen_api.Deallocate(ti,(unsigned char *)mdesc);
            if(!root_ok)return 0;
        }
    }

    jclass sys=(*env)->FindClass(env,"java/lang/System");
    jmethodID getProp=sys?(*env)->GetStaticMethodID(env,sys,"getProperty","(Ljava/lang/String;)Ljava/lang/String;"):NULL;
    jstring key=getProp?(*env)->NewStringUTF(env,"sun.java.command"):NULL;
    jstring cmd=key?(jstring)(*env)->CallStaticObjectMethod(env,sys,getProp,key):NULL;
    if(key)(*env)->DeleteLocalRef(env,key);
    if(sys)(*env)->DeleteLocalRef(env,sys);
    if((*env)->ExceptionCheck(env)||!cmd){
        if((*env)->ExceptionCheck(env))(*env)->ExceptionClear(env);
        if(cmd)(*env)->DeleteLocalRef(env,cmd);
        return 0;
    }
    const char *utf=(*env)->GetStringUTFChars(env,cmd,NULL);
    int cmd_ok=0;
    if(utf&&utf[0]){
        if(!strstr(utf,"BootstrapLauncher")&&!strstr(utf,"ModLauncher")&&!strstr(utf,"cpw.mods.")
                &&(strstr(utf,".jar")||strstr(utf,".JAR")||strstr(utf,"TranscenJarLauncher"))){
            cmd_ok=1;
        }
    }
    if(utf)(*env)->ReleaseStringUTFChars(env,cmd,utf);
    (*env)->DeleteLocalRef(env,cmd);
    return cmd_ok;
}
static jobjectArray JNICALL transcen_jar_prepare_launch(JNIEnv *env,jclass self,jstring path,jint flags,jbyteArray digests,jobjectArray extra_paths){
    (void)self;
    if(!transcen_verify_standalone_jar_launcher(env))return NULL;
    if(!path||flags<0||(flags&~63))return NULL;
    jsize jar_len=(*env)->GetStringLength(env,path);
    if(jar_len<=0||jar_len>=32760)return NULL;
    wchar_t *jar_w=HeapAlloc(GetProcessHeap(),0,((size_t)jar_len+1)*sizeof(wchar_t));
    if(!jar_w)return NULL;
    (*env)->GetStringRegion(env,path,0,jar_len,(jchar *)jar_w);
    jar_w[jar_len]=L'\0';
    if((*env)->ExceptionCheck(env)||wmemchr(jar_w,L'\0',(size_t)jar_len)){
        HeapFree(GetProcessHeap(),0,jar_w);return NULL;
    }

    unsigned char *raw_digests=NULL;
    size_t digest_count=0;
    if(digests){
        jsize dlen=(*env)->GetArrayLength(env,digests);
        if(dlen<0||dlen%32||dlen>32768){HeapFree(GetProcessHeap(),0,jar_w);return NULL;}
        if(dlen>0){
            raw_digests=HeapAlloc(GetProcessHeap(),0,(size_t)dlen);
            if(!raw_digests){HeapFree(GetProcessHeap(),0,jar_w);return NULL;}
            (*env)->GetByteArrayRegion(env,digests,0,dlen,(jbyte *)raw_digests);
            if((*env)->ExceptionCheck(env)){HeapFree(GetProcessHeap(),0,raw_digests);HeapFree(GetProcessHeap(),0,jar_w);return NULL;}
            digest_count=(size_t)dlen/32;
        }
    }
    wchar_t **raw_paths=NULL;
    size_t valid_paths=0;
    if(extra_paths){
        jsize pcount=(*env)->GetArrayLength(env,extra_paths);
        if(pcount<0||pcount>512){if(raw_digests)HeapFree(GetProcessHeap(),0,raw_digests);HeapFree(GetProcessHeap(),0,jar_w);return NULL;}
        if(pcount>0){
            raw_paths=HeapAlloc(GetProcessHeap(),HEAP_ZERO_MEMORY,(size_t)pcount*sizeof(wchar_t *));
            if(!raw_paths){if(raw_digests)HeapFree(GetProcessHeap(),0,raw_digests);HeapFree(GetProcessHeap(),0,jar_w);return NULL;}
            for(jsize i=0;i<pcount;i++){
                jstring item=(jstring)(*env)->GetObjectArrayElement(env,extra_paths,i);
                if(!item)continue;
                jsize slen=(*env)->GetStringLength(env,item);
                if(slen>0&&slen<4096){
                    wchar_t *w=HeapAlloc(GetProcessHeap(),0,((size_t)slen+1)*sizeof(wchar_t));
                    if(w){
                        (*env)->GetStringRegion(env,item,0,slen,(jchar *)w);
                        w[slen]=L'\0';
                        if(!(*env)->ExceptionCheck(env)&&!wmemchr(w,L'\0',(size_t)slen))raw_paths[valid_paths++]=w;
                        else HeapFree(GetProcessHeap(),0,w);
                    }
                }
                (*env)->DeleteLocalRef(env,item);
            }
        }
    }
    unsigned char restart_secret[32];
    for(size_t i=0;i<32;i++)restart_secret[i]=(unsigned char)((transcen_k0[i]^transcen_k1[i])^((transcen_k2[i]&~transcen_k3[i])|(~transcen_k2[i]&transcen_k3[i])));
    reinforce2_set_restart_secret(restart_secret);
    SecureZeroMemory(restart_secret,sizeof(restart_secret));
    jobjectArray result=reinforce2_ensure_sha256()
            ?transcen_build_agent_shm_ex(env,1,jar_w,flags,raw_digests,digest_count,(const wchar_t *const *)raw_paths,valid_paths)
            :NULL;
    if(raw_digests)HeapFree(GetProcessHeap(),0,raw_digests);
    if(raw_paths){
        for(size_t i=0;i<valid_paths;i++)HeapFree(GetProcessHeap(),0,raw_paths[i]);
        HeapFree(GetProcessHeap(),0,raw_paths);
    }
    HeapFree(GetProcessHeap(),0,jar_w);
    return result;
}
static int transcen_hash_self_module(void){
    if(transcen_boot_self_digest_ready)return 1;
    HMODULE self_module=NULL;
    if(!GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS|GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
            (LPCWSTR)(const void *)&transcen_hash_self_module,&self_module)||!self_module)return 0;
    wchar_t *path=HeapAlloc(GetProcessHeap(),0,32768*sizeof(wchar_t));
    if(!path)return 0;
    DWORD len=GetModuleFileNameW(self_module,path,32768);
    HANDLE file=(len&&len<32768)?CreateFileW(path,GENERIC_READ,
            FILE_SHARE_READ|FILE_SHARE_WRITE|FILE_SHARE_DELETE,NULL,OPEN_EXISTING,FILE_ATTRIBUTE_NORMAL,NULL):INVALID_HANDLE_VALUE;
    HeapFree(GetProcessHeap(),0,path);
    if(file==INVALID_HANDLE_VALUE)return 0;
    BCRYPT_ALG_HANDLE alg=NULL;
    BCRYPT_HASH_HANDLE hash=NULL;
    unsigned char *buf=HeapAlloc(GetProcessHeap(),0,65536);
    int ok=0;
    if(buf&&BCryptOpenAlgorithmProvider(&alg,BCRYPT_SHA256_ALGORITHM,NULL,0)>=0
            &&BCryptCreateHash(alg,&hash,NULL,0,NULL,0,0)>=0){
        DWORD read_bytes=0;
        NTSTATUS st=0;
        while(ReadFile(file,buf,65536,&read_bytes,NULL)&&read_bytes>0){
            st=BCryptHashData(hash,buf,read_bytes,0);
            if(st<0)break;
        }
        if(st>=0&&read_bytes==0&&BCryptFinishHash(hash,transcen_boot_self_digest,32,0)>=0){
            transcen_boot_self_digest_ready=1;
            ok=1;
        }
    }
    if(hash)BCryptDestroyHash(hash);
    if(alg)BCryptCloseAlgorithmProvider(alg,0);
    if(buf)HeapFree(GetProcessHeap(),0,buf);
    CloseHandle(file);
    return ok;
}
static jbyteArray JNICALL transcen_boot_handshake(JNIEnv *env,jclass self,jbyteArray nonce){
    (void)self;
    if(!nonce||!transcen_boot_self_digest_ready||(*env)->GetArrayLength(env,nonce)!=32)return NULL;
    unsigned char challenge[32];
    (*env)->GetByteArrayRegion(env,nonce,0,32,(jbyte *)challenge);
    if((*env)->ExceptionCheck(env))return NULL;
    uint64_t pid=(uint64_t)GetCurrentProcessId();
    uint32_t ready=InterlockedCompareExchange(&transcen_ready,0,0)?1u:0u;
    unsigned char pid_le[8];
    unsigned char ready_le[4];
    for(int i=0;i<8;i++)pid_le[i]=(unsigned char)((pid>>(i*8))&0xFFu);
    for(int i=0;i<4;i++)ready_le[i]=(unsigned char)((ready>>(i*8))&0xFFu);
    BCRYPT_ALG_HANDLE alg=NULL;
    BCRYPT_HASH_HANDLE hash=NULL;
    unsigned char digest[32];
    static const char domain[]="transcen-native-live-v1";
    int ok=0;
    if(BCryptOpenAlgorithmProvider(&alg,BCRYPT_SHA256_ALGORITHM,NULL,0)>=0
            &&BCryptCreateHash(alg,&hash,NULL,0,NULL,0,0)>=0){
        NTSTATUS st=BCryptHashData(hash,(PUCHAR)domain,(ULONG)(sizeof(domain)-1),0);
        if(st>=0)st=BCryptHashData(hash,challenge,32,0);
        if(st>=0)st=BCryptHashData(hash,transcen_boot_self_digest,32,0);
        if(st>=0)st=BCryptHashData(hash,pid_le,8,0);
        if(st>=0)st=BCryptHashData(hash,ready_le,4,0);
        if(st>=0)st=BCryptFinishHash(hash,digest,32,0);
        ok=st>=0;
    }
    if(hash)BCryptDestroyHash(hash);
    if(alg)BCryptCloseAlgorithmProvider(alg,0);
    if(!ok)return NULL;
    jbyteArray out=(*env)->NewByteArray(env,32);
    if(out)(*env)->SetByteArrayRegion(env,out,0,32,(const jbyte *)digest);
    return out;
}
static jclass transcen_find_boot_class(JNIEnv *env){
    jclass boot=(*env)->FindClass(env,TRANSCEN_BOOT_CLASS);
    if(boot)return boot;
    (*env)->ExceptionClear(env);
    jvmtiFrameInfo frames[32];
    jint frame_count=0;
    if(transcen_api.GetStackTrace(ti,NULL,0,32,frames,&frame_count)==JVMTI_ERROR_NONE){
        for(jint i=0;i<frame_count;i++){
            jclass decl=NULL;
            if(transcen_api.GetMethodDeclaringClass(ti,frames[i].method,&decl)==JVMTI_ERROR_NONE&&decl){
                char *sig=NULL;
                int match=0;
                if(transcen_api.GetClassSignature(ti,decl,&sig,NULL)==JVMTI_ERROR_NONE&&sig){
                    match=!strcmp(sig,TRANSCEN_BOOT_SIG);
                    transcen_api.Deallocate(ti,(unsigned char *)sig);
                }
                if(match)return decl;
                (*env)->DeleteLocalRef(env,decl);
            }
        }
    }
    jint count=0;
    jclass *loaded=NULL;
    if(transcen_api.GetLoadedClasses(ti,&count,&loaded)==JVMTI_ERROR_NONE&&loaded){
        jclass found=NULL;
        for(jint i=0;i<count;i++){
            if(!found){
                char *sig=NULL;
                if(transcen_api.GetClassSignature(ti,loaded[i],&sig,NULL)==JVMTI_ERROR_NONE&&sig){
                    if(!strcmp(sig,TRANSCEN_BOOT_SIG))found=loaded[i];
                    transcen_api.Deallocate(ti,(unsigned char *)sig);
                }
                if(found)continue;
            }
            (*env)->DeleteLocalRef(env,loaded[i]);
        }
        transcen_api.Deallocate(ti,(unsigned char *)loaded);
        return found;
    }
    return NULL;
}
typedef BOOL (WINAPI *transcen_memory_writer)(HANDLE,LPVOID,LPCVOID,SIZE_T,SIZE_T *);
static transcen_memory_writer transcen_write_original;
static volatile LONG transcen_memory_reported;

typedef struct {jvmtiEnv external; jint magic,version; void *next;} transcen_environment_header;
static int transcen_environment_overlap(uintptr_t address,SIZE_T length,jvmtiEnv *environment){
    if(!environment||!length)return 0;
    uintptr_t start=(uintptr_t)environment;
    SIZE_T protected_size=sizeof(transcen_environment_header)+2*sizeof(void *)+sizeof(jvmtiEventCallbacks);
    return address>=start?address-start<protected_size:length>start-address;
}
static BOOL WINAPI transcen_write_guard(HANDLE process,LPVOID destination,LPCVOID source,SIZE_T length,SIZE_T *written){
    if(GetProcessId(process)==GetCurrentProcessId()){
        uintptr_t address=(uintptr_t)destination;
        int blocked=reinforce2_deny_native_write(destination,length,__builtin_return_address(0))
                ||transcen_environment_overlap(address,length,ti)
                ||transcen_environment_overlap(address,length,transcen_linkage_ti)
                ||transcen_environment_overlap(address,length,transcen_pending_ti);
        if(!blocked&&length==sizeof(void *)&&transcen_memory(destination,length,0)&&transcen_memory(source,length,0)){
            void *old_value=*(void **)destination,*new_value=*(void *const *)source;
            blocked=old_value!=new_value&&old_value&&(old_value==ti||old_value==transcen_linkage_ti||old_value==transcen_pending_ti);
        }
        if(blocked){
            if(written)*written=0;
            SetLastError(ERROR_ACCESS_DENIED);
            if(InterlockedCompareExchange(&transcen_memory_reported,1,0)==0)
                fprintf(stderr,"[transcen-main] External overwrite/unlink of own JVMTI environment blocked\n");
            return FALSE;
        }
    }
    return transcen_write_original(process,destination,source,length,written);
}
typedef jclass (JNICALL *define0_fn)(JNIEnv *, jclass, jobject, jclass, jstring,
        jbyteArray, jint, jint, jobject, jboolean, jint, jobject);
static define0_fn original_define0;

static void transcen_throw(JNIEnv *env, const char *type, const char *message) {
    if ((*env)->ExceptionCheck(env)) return;
    jclass error = (*env)->FindClass(env, type);
    if (error) {
        (*env)->ThrowNew(env, error, message);
        (*env)->DeleteLocalRef(env, error);
    }
}

static uint64_t transcen_hash(uint64_t a,uint64_t b){uint64_t x=a^(b+0x9E3779B97F4A7C15ULL);x^=x>>30;x*=0xBF58476D1CE4E5B9ULL;x^=x>>27;return x;}
static int transcen_fact_grow(void){
    size_t next=transcen_capacity?transcen_capacity*2:256;transcen_fact *table=(transcen_fact *)calloc(next,sizeof(transcen_fact));if(!table)return 0;
    for(size_t i=0;i<transcen_capacity;i++)if(transcen_facts[i].used){size_t at=(size_t)transcen_hash(transcen_facts[i].most,transcen_facts[i].least)&(next-1);while(table[at].used)at=(at+1)&(next-1);table[at]=transcen_facts[i];}
    free(transcen_facts);transcen_facts=table;transcen_capacity=next;return 1;
}
static void JNICALL transcen_ban(JNIEnv *env,jclass self,jobject uuid){
    (void)self;if(!uuid)return;uint64_t a=(uint64_t)(*env)->GetLongField(env,uuid,transcen_uuid_most)^transcen_salt,b=(uint64_t)(*env)->GetLongField(env,uuid,transcen_uuid_least)^(transcen_salt<<1);
    AcquireSRWLockExclusive(&transcen_fact_lock);
    if((!transcen_capacity||transcen_count*10>=transcen_capacity*7)&&!transcen_fact_grow()){ReleaseSRWLockExclusive(&transcen_fact_lock);transcen_throw(env,"java/lang/OutOfMemoryError","Native terminal ledger allocation failed");return;}
    size_t at=(size_t)transcen_hash(a,b)&(transcen_capacity-1);while(transcen_facts[at].used&&(transcen_facts[at].most!=a||transcen_facts[at].least!=b))at=(at+1)&(transcen_capacity-1);
    if(!transcen_facts[at].used){transcen_facts[at].used=1;transcen_facts[at].most=a;transcen_facts[at].least=b;transcen_count++;}ReleaseSRWLockExclusive(&transcen_fact_lock);
}
static jboolean JNICALL transcen_banned(JNIEnv *env,jclass self,jobject uuid){
    (void)self;if(!uuid)return JNI_FALSE;uint64_t a=(uint64_t)(*env)->GetLongField(env,uuid,transcen_uuid_most)^transcen_salt,b=(uint64_t)(*env)->GetLongField(env,uuid,transcen_uuid_least)^(transcen_salt<<1);jboolean found=JNI_FALSE;
    AcquireSRWLockShared(&transcen_fact_lock);if(transcen_capacity){size_t at=(size_t)transcen_hash(a,b)&(transcen_capacity-1);while(transcen_facts[at].used){if(transcen_facts[at].most==a&&transcen_facts[at].least==b){found=JNI_TRUE;break;}at=(at+1)&(transcen_capacity-1);}}ReleaseSRWLockShared(&transcen_fact_lock);return found;
}
static jfloat JNICALL transcen_vital(JNIEnv *env,jclass self){(void)env;(void)self;return 114514.0F;}

static jclass JNICALL transcen_object_class(JNIEnv *env,jclass self,jobject object){
    (void)self;
    if(!transcen_permit(env)){
        transcen_throw(env,"java/lang/SecurityException","Foreign object-class verification request");
        return NULL;
    }
    if(!object){
        transcen_throw(env,"java/lang/NullPointerException","Object-class verification requires an object");
        return NULL;
    }
    return (*env)->GetObjectClass(env,object);
}

static void transcen_trace_write_type(JNIEnv *env,const char *name){
    jclass type=(*env)->FindClass(env,name);if(!type)return;
    jobject loader=NULL;transcen_api.GetClassLoader(ti,type,&loader);
    fprintf(stderr,"[transcen-write-trace] type=%s bootstrap=%d\n",name,loader==NULL);
    if(loader)(*env)->DeleteLocalRef(env,loader);
    jint method_count=0; jmethodID *methods=NULL;
    jvmtiError error=transcen_api.GetClassMethods(ti,type,&method_count,&methods);
    if(!error)for(jint i=0;i<method_count;i++){
        char *method_name=NULL,*descriptor=NULL; jint modifiers=0,length=0;unsigned char *code=NULL;
        jvmtiError named=transcen_api.GetMethodName(ti,methods[i],&method_name,&descriptor,NULL);
        if(!named&&method_name&&(!strcmp(method_name,"transcenApply")||!strcmp(method_name,"transcenWord")
                ||!strcmp(method_name,"putIntVolatile")||!strcmp(method_name,"putLongVolatile"))){
            transcen_api.GetMethodModifiers(ti,methods[i],&modifiers);
            jvmtiError byte_error=transcen_api.GetBytecodes(ti,methods[i],&length,&code);
            fprintf(stderr,"[transcen-write-trace] method=%s.%s%s flags=0x%x bytecode-error=%d code=",name,method_name,descriptor?descriptor:"?",modifiers,byte_error);
            if(!byte_error)for(jint k=0;k<length;k++)fprintf(stderr,"%02x",code[k]);
            fprintf(stderr,"\n");if(code)transcen_api.Deallocate(ti,code);
        }
        if(method_name)transcen_api.Deallocate(ti,(unsigned char *)method_name);
        if(descriptor)transcen_api.Deallocate(ti,(unsigned char *)descriptor);
    }
    if(methods)transcen_api.Deallocate(ti,(unsigned char *)methods);
    jint pool_count=0,pool_size=0;unsigned char *pool=NULL;
    jvmtiError pool_error=transcen_api.GetConstantPool(ti,type,&pool_count,&pool_size,&pool);
    fprintf(stderr,"[transcen-write-trace] pool=%s count=%d error=%d hex=",name,pool_count,pool_error);
    if(!pool_error)for(jint k=0;k<pool_size;k++)fprintf(stderr,"%02x",pool[k]);
    fprintf(stderr,"\n");if(pool)transcen_api.Deallocate(ti,pool);
    (*env)->DeleteLocalRef(env,type);
}
static void JNICALL transcen_trace_klass_write(JNIEnv *env,jclass self){
    (void)self;static volatile LONG reported;
    if(!transcen_permit(env)){transcen_throw(env,"java/lang/SecurityException","Foreign write diagnostic request");return;}
    if(InterlockedCompareExchange(&reported,1,0)!=0)return;
    transcen_trace_write_type(env,"transcen/reinforced/TranscenKlass");
    if(!(*env)->ExceptionCheck(env))transcen_trace_write_type(env,"sun/misc/Unsafe");
    if(!(*env)->ExceptionCheck(env))transcen_trace_write_type(env,"jdk/internal/misc/Unsafe");
    fflush(stderr);
}
static jboolean JNICALL transcen_capturing(JNIEnv *env,jclass self){
    (void)env;(void)self;
    return (ULONG_PTR)TlsGetValue(tls)==transcen_capture_context?JNI_TRUE:JNI_FALSE;
}
typedef jint (JNICALL *jni_register_natives_fn)(JNIEnv *, jclass, const JNINativeMethod *, jint);
static jni_register_natives_fn original_register_natives;
typedef void (JNICALL *jni_set_static_obj_fn)(JNIEnv *, jclass, jfieldID, jobject);
static jni_set_static_obj_fn original_set_static_obj;
static void JNICALL transcen_set_static_obj_guard(JNIEnv *env, jclass clazz, jfieldID field, jobject value) {
    if (!value && clazz && field) {
        reinforce2_note_static_object_clear(env, clazz, field, __builtin_return_address(0));
    }
    if (original_set_static_obj) original_set_static_obj(env, clazz, field, value);
}
static volatile LONG wrapped_jni_logs;
static volatile LONG denied_jni_logs;
static jint JNICALL transcen_register_natives_guard(JNIEnv *env, jclass clazz,
        const JNINativeMethod *methods, jint nMethods) {
    if (!original_register_natives) return JNI_ERR;
    if (clazz && methods && nMethods > 0 && nMethods <= 256) {
        int strict_dll = !(reinforce2_configuration_flags() & TRANSCEN_WEAK_DLL);
        int any_untrusted = 0;
        for (jint i = 0; i < nMethods; i++) {
            if (methods[i].fnPtr && !reinforce2_is_trusted_native_code(methods[i].fnPtr)) {
                any_untrusted = 1;
                break;
            }
        }
        if (any_untrusted) {
            if (strict_dll) {
                reinforce2_note_denied_load();
                for (jint i = 0; i < nMethods; i++) {
                    if (methods[i].fnPtr && !reinforce2_is_trusted_native_code(methods[i].fnPtr)) {
                        if (InterlockedIncrement(&denied_jni_logs) <= 24) {
                            MEMORY_BASIC_INFORMATION mbi;
                            int is_img = VirtualQuery(methods[i].fnPtr, &mbi, sizeof(mbi)) && mbi.Type == MEM_IMAGE;
                            fprintf(stderr, "[reinforce2] Untrusted JNI RegisterNatives denied method=%s%s fn=%p image=%d\n",
                                    methods[i].name ? methods[i].name : "?",
                                    methods[i].signature ? methods[i].signature : "?",
                                    methods[i].fnPtr, is_img);
                            fflush(stderr);
                        }
                    }
                }
                if (env && !(*env)->ExceptionCheck(env)) {
                    transcen_throw(env, "java/lang/UnsatisfiedLinkError", "Native registration denied by verified Transcen image policy");
                }
                return JNI_ERR;
            }
            JNINativeMethod *wrapped = (JNINativeMethod *)HeapAlloc(GetProcessHeap(), 0, (size_t)nMethods * sizeof(JNINativeMethod));
            if (wrapped) {
                for (jint i = 0; i < nMethods; i++) {
                    wrapped[i] = methods[i];
                    if (wrapped[i].fnPtr && !reinforce2_is_trusted_native_code(wrapped[i].fnPtr)) {
                        void *orig_fn = wrapped[i].fnPtr;
                        wrapped[i].fnPtr = reinforce2_wrap_foreign_jni(orig_fn);
                        if (InterlockedIncrement(&wrapped_jni_logs) <= 16) {
                            fprintf(stderr, "[reinforce2] Wrapped foreign JNI RegisterNatives method=%s%s fn=%p -> %p\n",
                                    wrapped[i].name ? wrapped[i].name : "?",
                                    wrapped[i].signature ? wrapped[i].signature : "?",
                                    orig_fn, wrapped[i].fnPtr);
                            fflush(stderr);
                        }
                    }
                }
                jint r = original_register_natives(env, clazz, wrapped, nMethods);
                HeapFree(GetProcessHeap(), 0, wrapped);
                return r;
            }
        }
    }
    return original_register_natives(env, clazz, methods, nMethods);
}

static void JNICALL transcen_bind(jvmtiEnv *j,JNIEnv *env,jthread thread,jmethodID method,void *address,void **replacement){
    (void)j;(void)env;(void)thread;LONG count=transcen_bound_count;for(LONG i=0;i<count;i++)if(method==transcen_bound_ids[i]){*replacement=transcen_bound_addresses[i];return;}
    reinforce2_enforce_disabled_binding(method,replacement);
    if(replacement&&!*replacement&&address&&!reinforce2_is_trusted_native_code(address)){
        if(!(reinforce2_configuration_flags()&TRANSCEN_WEAK_DLL)){
            reinforce2_note_denied_load();
            *replacement=reinforce2_denied_jni_stub_addr();
            if(InterlockedIncrement(&denied_jni_logs)<=24){
                MEMORY_BASIC_INFORMATION mbi;
                int is_img=VirtualQuery(address,&mbi,sizeof(mbi))&&mbi.Type==MEM_IMAGE;
                fprintf(stderr,"[reinforce2] Untrusted NativeMethodBind denied fn=%p image=%d\n",address,is_img);
                fflush(stderr);
            }
        }else{
            *replacement=reinforce2_wrap_foreign_jni(address);
        }
    }
}
static int transcen_has_authority(const char *name){
    if(!name)return 0;
    for(size_t i=0;i<sizeof(transcen_authority)/sizeof(transcen_authority[0]);i++)
        if(transcen_authority_match_name(&transcen_authority[i],name))return 1;
    return 0;
}
static int transcen_is_trusted_boot_loader(JNIEnv *env,jvmtiEnv *jenv,jobject loader){
    if(!loader)return 1;
    if(transcen_boot_loader){
        return (*env)->IsSameObject(env,loader,transcen_boot_loader)?1:0;
    }
    if(!jenv)return 0;
    jclass lcls=(*env)->GetObjectClass(env,loader);
    if(!lcls)return 0;
    char *lsig=NULL;
    int ok=0;
    if(transcen_api.GetClassSignature(jenv,lcls,&lsig,NULL)==JVMTI_ERROR_NONE&&lsig){
        if(!strcmp(lsig,"Lcpw/mods/cl/ModuleClassLoader;")
                ||!strcmp(lsig,"Ljdk/internal/loader/ClassLoaders$AppClassLoader;"))ok=1;
        transcen_api.Deallocate(jenv,(unsigned char *)lsig);
    }
    (*env)->DeleteLocalRef(env,lcls);
    return ok;
}
static int transcen_restore(JNIEnv *env,jvmtiEnv *j,const char *name,jint *size,unsigned char **bytes){
    for(size_t i=0;i<sizeof(transcen_authority)/sizeof(transcen_authority[0]);i++)if(transcen_authority_match_name(&transcen_authority[i],name)){
        unsigned char *out=NULL;
        jvmtiError aerr=transcen_api.Allocate(j,transcen_authority[i].size,&out);
        if(aerr!=JVMTI_ERROR_NONE&&g_fortress.vtable_valid&&ti&&g_fortress.jvm_clean_vtable.Allocate){
            aerr=g_fortress.jvm_clean_vtable.Allocate(ti,transcen_authority[i].size,&out);
        }
        if(aerr!=JVMTI_ERROR_NONE||!out){
            fprintf(stderr,"[reinforced-layer] transcen_restore Allocate failed class=%s size=%d err=%d\n",name,(int)transcen_authority[i].size,(int)aerr);
            fflush(stderr);
            transcen_throw(env,"java/lang/OutOfMemoryError","Sealed own authority allocation failed");return -1;
        }
        NTSTATUS status=transcen_unseal_authority(&transcen_authority[i],out);
        if(status<0){
            fprintf(stderr,"[reinforced-layer] sealed authority authentication failed class=%s status=0x%08lx; definition rejected\n",name,(unsigned long)status);
            SecureZeroMemory(out,(size_t)transcen_authority[i].size);transcen_api.Deallocate(j,out);
            transcen_throw(env,"java/lang/SecurityException","Own class authority authentication failed");return -1;
        }
        *size=transcen_authority[i].size;*bytes=out;return 1;
    }return 0;
}

static jboolean JNICALL transcen_own(JNIEnv *env,jclass self,jclass type){
    (void)self;jvmtiEnv *jenv=fortress_active_env(ti);if(!jenv)return JNI_FALSE;
    jobject loader=NULL;char *signature=NULL;int own=0;
    if(transcen_api.GetClassLoader(jenv,type,&loader)!=JVMTI_ERROR_NONE)return JNI_FALSE;
    if(loader){(*env)->DeleteLocalRef(env,loader);return JNI_FALSE;}
    if(transcen_api.GetClassSignature(jenv,type,&signature,NULL)==JVMTI_ERROR_NONE&&signature){
        size_t length=strlen(signature);if(length>2){signature[length-1]=0;own=transcen_has_authority(signature+1);}
        transcen_api.Deallocate(jenv,(unsigned char *)signature);
    }return own?JNI_TRUE:JNI_FALSE;
}
static jboolean JNICALL transcen_own_authority(JNIEnv *env,jclass self,jclass type){
    (void)self;jvmtiEnv *jenv=fortress_active_env(ti);if(!jenv||!type)return JNI_FALSE;
    jobject loader=NULL;char *signature=NULL;int own=0;
    if(transcen_api.GetClassLoader(jenv,type,&loader)!=JVMTI_ERROR_NONE)return JNI_FALSE;
    int trusted=transcen_is_trusted_boot_loader(env,jenv,loader);
    if(loader)(*env)->DeleteLocalRef(env,loader);
    if(!trusted)return JNI_FALSE;
    if(transcen_api.GetClassSignature(jenv,type,&signature,NULL)==JVMTI_ERROR_NONE&&signature){
        size_t length=strlen(signature);
        if(length>2){signature[length-1]=0;own=transcen_has_authority(signature+1);}
        transcen_api.Deallocate(jenv,(unsigned char *)signature);
    }
    return own?JNI_TRUE:JNI_FALSE;
}
static void allow_runtime(JNIEnv *env, jclass type) {
    if (!type || !layer_module) return;
    jvmtiEnv *jenv=fortress_active_env(ti);if(!jenv)return;
    jobject module = (*env)->GetModule(env, type);
    if (module) {
        jvmtiError err = transcen_api.AddModuleReads(jenv, module, layer_module);
        if (err != JVMTI_ERROR_NONE && g_fortress.stealth_valid) {
            jvmtiEnv *st = (jvmtiEnv *)g_fortress.stealth_env_mem;
            if (st && st != jenv) transcen_api.AddModuleReads(st, module, layer_module);
        }
        (*env)->DeleteLocalRef(env, module);
    }
}
static jobject transcen_class_loader_of(JNIEnv *env,jclass cls){
    (void)env;
    jvmtiEnv *jenv=fortress_active_env(ti);
    jobject loader=NULL;
    if(!jenv||!cls)return NULL;
    if(transcen_api.GetClassLoader(jenv,cls,&loader)!=JVMTI_ERROR_NONE)return NULL;
    return loader;
}
static jbyteArray patch(JNIEnv *env, jobject loader, jbyteArray input,jclass redef,int hidden,int early_bootstrap,jobject domain) {
    if (TlsGetValue(tls)) return NULL;
    TlsSetValue(tls, (void *)1);
    jbyteArray output = early_bootstrap ? (*env)->CallStaticObjectMethod(env,layer,
            early_bootstrap==1?transform_early_process:early_bootstrap==2?transform_early_thread:early_bootstrap==3?transform_early_unsafe:early_bootstrap==4?transform_early_exit:early_bootstrap==5?transform_early_instrumentation:transform_early_collections,input)
        : hidden ? (*env)->CallStaticObjectMethod(env,layer,transform_hidden,loader,input)
                 : (*env)->CallStaticObjectMethod(env,layer,transform,loader,input,redef,domain);
    TlsSetValue(tls, NULL);
    return (*env)->ExceptionCheck(env) ? NULL : output;
}
static int transcen_transform_class_bytes(JNIEnv *env,jvmtiEnv *j,jclass redef,jobject loader,
        const char *name,jobject pd,jint size,const unsigned char *bytes,
        jint *out_size,unsigned char **out_bytes,int use_malloc,int hidden) {
    jvmtiEnv *jalloc=fortress_active_env(j?j:ti);
    if(!jalloc||!bytes||size<=0||!out_size||!out_bytes)return 0;
    *out_size=0;*out_bytes=NULL;
    if(hidden){
        if(TlsGetValue(tls))return 0;
        jbyteArray input=(*env)->NewByteArray(env,size);
        if(!input)return 0;
        (*env)->SetByteArrayRegion(env,input,0,size,(const jbyte *)bytes);
        jbyteArray output=patch(env,loader,input,NULL,1,0,pd);
        int changed=0;
        if(output){
            jsize length=(*env)->GetArrayLength(env,output);
            unsigned char *buffer=use_malloc?(unsigned char *)malloc((size_t)length):NULL;
            jvmtiError aerr=use_malloc?(buffer?JVMTI_ERROR_NONE:JVMTI_ERROR_OUT_OF_MEMORY):transcen_api.Allocate(jalloc,length,&buffer);
            if(aerr==JVMTI_ERROR_NONE&&buffer){
                (*env)->GetByteArrayRegion(env,output,0,length,(jbyte *)buffer);
                *out_size=length;*out_bytes=buffer;changed=1;
            }
            (*env)->DeleteLocalRef(env,output);
        }
        (*env)->DeleteLocalRef(env,input);
        return changed;
    }
    int early_bootstrap=0;
    if(!loader&&redef&&name){
        if(!strcmp(name,"java/lang/ProcessBuilder"))early_bootstrap=1;
        if(!strcmp(name,"java/lang/Thread"))early_bootstrap=2;
        if(!strcmp(name,"sun/misc/Unsafe")||!strcmp(name,"jdk/internal/misc/Unsafe"))early_bootstrap=3;
        if(!strcmp(name,"java/lang/Runtime")||!strcmp(name,"java/lang/Shutdown")||!strcmp(name,"java/lang/System"))early_bootstrap=4;
        if(!strcmp(name,"sun/instrument/TransformerManager"))early_bootstrap=5;
        if(!strcmp(name,"java/util/ArrayList")||!strcmp(name,"java/util/LinkedList")
                ||!strcmp(name,"java/util/HashMap")||!strcmp(name,"java/util/LinkedHashMap")
                ||!strcmp(name,"java/util/HashSet")||!strcmp(name,"java/util/concurrent/CopyOnWriteArrayList")
                ||!strcmp(name,"java/util/concurrent/ConcurrentHashMap")||!strcmp(name,"java/util/Arrays"))
            early_bootstrap=6;
    }
    unsigned char *restored_image=NULL;
    jint restored_size=0;
    int authority_status=0;
    if(name&&transcen_has_authority(name)){
        if(transcen_is_trusted_boot_loader(env,jalloc,loader)){
            authority_status=transcen_restore(env,jalloc,name,&restored_size,&restored_image);
        }else{
            fprintf(stderr,"[reinforced-layer] Blocked untrusted classloader defining sealed authority class=%s\n",name);
            fflush(stderr);
            transcen_throw(env,"java/lang/SecurityException","Untrusted classloader attempted to define protected class");
            return -1;
        }
    }
    if(authority_status<0)return -1;
    if(authority_status>0){
        if(early_bootstrap!=3){
            if(use_malloc){
                unsigned char *mcopy=(unsigned char *)malloc((size_t)restored_size);
                if(mcopy){memcpy(mcopy,restored_image,(size_t)restored_size);*out_bytes=mcopy;*out_size=restored_size;}
                transcen_api.Deallocate(jalloc,restored_image);
                return mcopy?1:0;
            }
            *out_bytes=restored_image;*out_size=restored_size;return 1;
        }
        bytes=restored_image;size=restored_size;
    }
    if(!early_bootstrap&&(!loader||(transcen_platform_loader&&(*env)->IsSameObject(env,loader,transcen_platform_loader)))){
        if(restored_image)transcen_api.Deallocate(jalloc,restored_image);
        return 0;
    }
    void *context=TlsGetValue(tls);
    if(context&&(transcen_boot_loader&&(*env)->IsSameObject(env,loader,transcen_boot_loader))){
        if(restored_image)transcen_api.Deallocate(jalloc,restored_image);
        return 0;
    }
    if(context==(void *)3){
        transcen_throw(env,"java/lang/IllegalStateException","Recursive minimal class guard was not preloaded");
        if(restored_image)transcen_api.Deallocate(jalloc,restored_image);
        return 0;
    }
    jbyteArray input=(*env)->NewByteArray(env,size);
    if(!input){if(restored_image)transcen_api.Deallocate(jalloc,restored_image);return 0;}
    (*env)->SetByteArrayRegion(env,input,0,size,(const jbyte *)bytes);
    if(restored_image)transcen_api.Deallocate(jalloc,restored_image);
    jbyteArray output;
    if(context){
        TlsSetValue(tls,(void *)3);
        output=(*env)->CallStaticObjectMethod(env,layer,transform_deferred,loader,input);
        if(redef&&output&&!(*env)->ExceptionCheck(env))(*env)->CallStaticVoidMethod(env,layer,prepared_deferred,redef);
        TlsSetValue(tls,context);
    }else output=patch(env,loader,input,redef,0,early_bootstrap,pd);
    int changed=0;
    if(output){
        jsize length=(*env)->GetArrayLength(env,output);
        unsigned char *buffer=use_malloc?(unsigned char *)malloc((size_t)length):NULL;
        jvmtiError aerr=use_malloc?(buffer?JVMTI_ERROR_NONE:JVMTI_ERROR_OUT_OF_MEMORY):transcen_api.Allocate(jalloc,length,&buffer);
        if(aerr==JVMTI_ERROR_NONE&&buffer){
            (*env)->GetByteArrayRegion(env,output,0,length,(jbyte *)buffer);
            *out_size=length;*out_bytes=buffer;changed=1;
        }
        (*env)->DeleteLocalRef(env,output);
    }
    (*env)->DeleteLocalRef(env,input);
    return changed;
}
static void JNICALL load_hook(jvmtiEnv *j, JNIEnv *env, jclass redef, jobject loader,
        const char *name, jobject pd, jint size, const unsigned char *bytes,
        jint *new_size, unsigned char **new_bytes) {
    if(j==ti && transcen_is_primary_cflh_retired_cb())return;
    fortress_define_frame *df=fortress_current_define_frame();
    if(df&&df->active){
        df->cflh_delivered=1;
        if(df->skip_cflh_transform)return;
        if(!redef){
            if(df->cflh_transformed)return;
            df->cflh_transformed=1;
        }
    }
    if (j == ti) reinforce2_audit_render_class(name, size, bytes,
            redef ? "redefine-input" : "define-input");
    else if (j == transcen_linkage_ti) reinforce2_audit_render_class(name, size, bytes,
            redef ? "linkage-redefine-input" : "linkage-define-input");
    if(j!=transcen_linkage_ti&&j!=transcen_pending_ti)transcen_record_callback(j,env,redef);

    if(transcen_transform_class_bytes(env,j,redef,loader,name,pd,size,bytes,new_size,new_bytes,0,0)>0){
        if(j==ti&&*new_bytes&&*new_size>0){
            reinforce2_audit_render_class(name,*new_size,*new_bytes,redef?"redefine-output":"define-output");
        }
    }
}
static void JNICALL prepared(jvmtiEnv *j, JNIEnv *env, jthread thread, jclass type) {
    (void)j; (void)thread; allow_runtime(env, type);
    if(prepared_deferred&&!(*env)->ExceptionCheck(env))(*env)->CallStaticVoidMethod(env,layer,prepared_deferred,type);
}
static jclass JNICALL define_hook(JNIEnv *env, jclass self, jobject loader, jclass lookup,
        jstring name, jbyteArray bytes, jint off, jint length, jobject pd,
        jboolean init, jint flags, jobject data) {
    jbyteArray input = NULL, output = NULL;

    if(!(flags&2)||!layer||!generated_runtime||!capture_hidden)return original_define0(env,self,loader,lookup,name,bytes,off,length,pd,init,flags,data);
    void *definition_context=TlsGetValue(tls);
    if(definition_context){

        int prev_hd=fortress_mark_hidden_define0(1,0);
        jclass result=original_define0(env,self,loader,lookup,name,bytes,off,length,pd,init,flags,data);
        fortress_mark_hidden_define0(0,prev_hd);
        if(result&&lookup&&bytes&&!(*env)->ExceptionCheck(env)){
            jbyteArray exact=bytes;
            if(off!=0||length!=(*env)->GetArrayLength(env,bytes)){
                exact=(*env)->NewByteArray(env,length);
                jbyte *raw=(*env)->GetByteArrayElements(env,bytes,NULL);
                if(exact&&raw)(*env)->SetByteArrayRegion(env,exact,0,length,raw+off);
                if(raw)(*env)->ReleaseByteArrayElements(env,bytes,raw,JNI_ABORT);
            }
            if(exact&&!(*env)->ExceptionCheck(env)){
                TlsSetValue(tls,(void *)transcen_capture_context);
                (*env)->CallStaticVoidMethod(env,layer,capture_hidden,result,lookup,exact);
                TlsSetValue(tls,definition_context);
            }
            if(exact&&exact!=bytes)(*env)->DeleteLocalRef(env,exact);
        }
        return (*env)->ExceptionCheck(env)?NULL:result;
    }
    TlsSetValue(tls,(void *)1);
    jboolean generated=(*env)->CallStaticBooleanMethod(env,layer,generated_runtime,lookup);
    TlsSetValue(tls,NULL);
    if((*env)->ExceptionCheck(env))return NULL;
    if(generated){
        int prev_hd=fortress_mark_hidden_define0(1,0);
        jclass res=original_define0(env,self,loader,lookup,name,bytes,off,length,pd,init,flags,data);
        fortress_mark_hidden_define0(0,prev_hd);
        return res;
    }
    if (bytes && length > 0 && !TlsGetValue(tls)) {
        allow_runtime(env, lookup);
        if (off == 0 && length == (*env)->GetArrayLength(env, bytes)) input = bytes;
        else {
            input = (*env)->NewByteArray(env, length);
            jbyte *raw = (*env)->GetByteArrayElements(env, bytes, NULL);
            if (input && raw) (*env)->SetByteArrayRegion(env, input, 0, length, raw + off);
            if (raw) (*env)->ReleaseByteArrayElements(env, bytes, raw, JNI_ABORT);
        }
        if (input) output = patch(env, loader, input,NULL,1,0,NULL);
    }
    if ((*env)->ExceptionCheck(env)) {
        if (input && input != bytes) (*env)->DeleteLocalRef(env, input);
        return NULL;
    }
    int prev_hd=fortress_mark_hidden_define0(1,0);
    jclass result = original_define0(env, self, loader, lookup, name, output ? output : bytes,
            output ? 0 : off, output ? (*env)->GetArrayLength(env, output) : length, pd, init, flags, data);
    fortress_mark_hidden_define0(0,prev_hd);
    if(result&&lookup&&input&&!(*env)->ExceptionCheck(env)){
        if(TlsSetValue(tls,(void *)transcen_capture_context)){
            (*env)->CallStaticVoidMethod(env,layer,capture_hidden,result,lookup,input);
            TlsSetValue(tls,NULL);
        }else transcen_throw(env,"java/lang/IllegalStateException","Hidden-class definition context unavailable");
    }
    if (output) (*env)->DeleteLocalRef(env, output);
    if (input && input != bytes) (*env)->DeleteLocalRef(env, input);
    return (*env)->ExceptionCheck(env) ? NULL : result;
}
static jobjectArray JNICALL fields(JNIEnv *env, jclass self, jclass type) {
    (void)self; jint count = 0; jfieldID *ids = NULL;
    jvmtiEnv *jenv=fortress_active_env(ti);
    jclass fc = (*env)->FindClass(env, "java/lang/reflect/Field");
    if (!jenv||transcen_api.GetClassFields(jenv, type, &count, &ids) != JVMTI_ERROR_NONE) count = 0;
    jobjectArray result = (*env)->NewObjectArray(env, count, fc, NULL);
    for (int i = 0; i < count; i++) {
        jint mods = 0; transcen_api.GetFieldModifiers(jenv, type, ids[i], &mods);
        jobject f = (*env)->ToReflectedField(env, type, ids[i], (mods & 8) ? JNI_TRUE : JNI_FALSE);
        if (f) { (*env)->SetObjectArrayElement(env, result, i, f); (*env)->DeleteLocalRef(env, f); }
    }
    if (jenv&&ids) transcen_api.Deallocate(jenv, (unsigned char *)ids);
    (*env)->DeleteLocalRef(env, fc); return result;
}
static jobject declaring(JNIEnv *env, jobject field) {
    jclass fc = (*env)->GetObjectClass(env, field);
    jmethodID m = (*env)->GetMethodID(env, fc, "getDeclaringClass", "()Ljava/lang/Class;");
    jobject result = (*env)->CallObjectMethod(env, field, m);
    (*env)->DeleteLocalRef(env, fc); return result;
}
static char field_type(JNIEnv *env, jclass type, jfieldID id, int *stat) {
    char *sig = NULL; jint mods = 0;
    jvmtiEnv *jenv=fortress_active_env(ti);if(!jenv){*stat=0;return 0;}
    transcen_api.GetFieldModifiers(jenv, type, id, &mods); *stat = (mods & 8) != 0;
    transcen_api.GetFieldName(jenv, type, id, NULL, &sig, NULL);
    char result = sig ? sig[0] : 0;
    if (sig) transcen_api.Deallocate(jenv, (unsigned char *)sig);
    (void)env;
    return result;
}
static jobject JNICALL read_field(JNIEnv *env, jclass self, jobject owner, jobject field) {
    (void)self; jfieldID id = (*env)->FromReflectedField(env, field);
    jclass type = (jclass)declaring(env, field); int stat = 0; char sig = field_type(env, type, id, &stat);
    jobject result = NULL;
    if (sig == 'L' || sig == '[') result = stat ? (*env)->GetStaticObjectField(env,type,id) : (*env)->GetObjectField(env,owner,id);
    else if (sig == 'Z') {
        jboolean value = stat ? (*env)->GetStaticBooleanField(env,type,id) : (*env)->GetBooleanField(env,owner,id);
        jclass b = (*env)->FindClass(env,"java/lang/Boolean");
        jmethodID of = (*env)->GetStaticMethodID(env,b,"valueOf","(Z)Ljava/lang/Boolean;");
        result = (*env)->CallStaticObjectMethod(env,b,of,value); (*env)->DeleteLocalRef(env,b);
    }
#define TRANSCEN_BOX(code,ctype,getter,wrapper,descriptor) \
    else if(sig==code){ctype v=stat?(*env)->GetStatic##getter##Field(env,type,id):(*env)->Get##getter##Field(env,owner,id); \
    jclass box=(*env)->FindClass(env,"java/lang/" wrapper);jmethodID of=(*env)->GetStaticMethodID(env,box,"valueOf","(" descriptor ")Ljava/lang/" wrapper ";"); \
    result=(*env)->CallStaticObjectMethod(env,box,of,v);(*env)->DeleteLocalRef(env,box);}
    TRANSCEN_BOX('B',jbyte,Byte,"Byte","B")
    TRANSCEN_BOX('C',jchar,Char,"Character","C")
    TRANSCEN_BOX('S',jshort,Short,"Short","S")
    TRANSCEN_BOX('I',jint,Int,"Integer","I")
    TRANSCEN_BOX('J',jlong,Long,"Long","J")
    TRANSCEN_BOX('F',jfloat,Float,"Float","F")
    TRANSCEN_BOX('D',jdouble,Double,"Double","D")
#undef TRANSCEN_BOX
    (*env)->DeleteLocalRef(env,type); return result;
}
static void JNICALL write_field(JNIEnv *env, jclass self, jobject owner, jobject field, jobject value) {
    if(!transcen_permit(env)){if(!(*env)->ExceptionCheck(env)){jclass error=(*env)->FindClass(env,"java/lang/SecurityException");if(error){(*env)->ThrowNew(env,error,"Foreign native field-write request");(*env)->DeleteLocalRef(env,error);}}return;}
    (void)self; jfieldID id = (*env)->FromReflectedField(env,field);
    jclass type = (jclass)declaring(env,field); int stat = 0; char sig = field_type(env,type,id,&stat);
    if (sig == 'L' || sig == '[') {
        if (stat) (*env)->SetStaticObjectField(env,type,id,value); else (*env)->SetObjectField(env,owner,id,value);
    } else if (sig == 'Z') {
        jclass b = (*env)->FindClass(env,"java/lang/Boolean");
        jmethodID bv = (*env)->GetMethodID(env,b,"booleanValue","()Z");
        jboolean v = (*env)->CallBooleanMethod(env,value,bv);
        if (stat) (*env)->SetStaticBooleanField(env,type,id,v); else (*env)->SetBooleanField(env,owner,id,v);
        (*env)->DeleteLocalRef(env,b);
    }
#define TRANSCEN_UNBOX(code,ctype,setter,wrapper,method,descriptor,call) \
    else if(sig==code){jclass box=(*env)->FindClass(env,"java/lang/" wrapper);jmethodID get=(*env)->GetMethodID(env,box,method,"()" descriptor); \
    ctype v=(*env)->Call##call##Method(env,value,get);if(stat)(*env)->SetStatic##setter##Field(env,type,id,v);else (*env)->Set##setter##Field(env,owner,id,v);(*env)->DeleteLocalRef(env,box);}
    TRANSCEN_UNBOX('B',jbyte,Byte,"Number","byteValue","B",Byte)
    TRANSCEN_UNBOX('C',jchar,Char,"Character","charValue","C",Char)
    TRANSCEN_UNBOX('S',jshort,Short,"Number","shortValue","S",Short)
    TRANSCEN_UNBOX('I',jint,Int,"Number","intValue","I",Int)
    TRANSCEN_UNBOX('J',jlong,Long,"Number","longValue","J",Long)
    TRANSCEN_UNBOX('F',jfloat,Float,"Number","floatValue","F",Float)
    TRANSCEN_UNBOX('D',jdouble,Double,"Number","doubleValue","D",Double)
#undef TRANSCEN_UNBOX
    (*env)->DeleteLocalRef(env,type);
}
static jobjectArray JNICALL classes(JNIEnv *env, jclass self) {
    (void)self; jint count = 0; jclass *loaded = NULL;
    jvmtiEnv *jenv=fortress_active_env(ti);
    if (!jenv||transcen_api.GetLoadedClasses(jenv,&count,&loaded) != JVMTI_ERROR_NONE) return NULL;
    jclass cc = (*env)->FindClass(env,"java/lang/Class");
    jobjectArray result = (*env)->NewObjectArray(env,count,cc,NULL);
    for (int i = 0; i < count; i++) { (*env)->SetObjectArrayElement(env,result,i,loaded[i]); (*env)->DeleteLocalRef(env,loaded[i]); }
    transcen_api.Deallocate(jenv,(unsigned char *)loaded); (*env)->DeleteLocalRef(env,cc); return result;
}

enum { TRANSCEN_LINKAGE_TYPES=5 };
static struct {
    jclass type;
    jint length;
    unsigned char *image;
} transcen_linkage[TRANSCEN_LINKAGE_TYPES];
static volatile LONG transcen_linkage_allocation_failed;

static void JNICALL transcen_linkage_hook(jvmtiEnv *j,JNIEnv *env,jclass redef,jobject loader,
        const char *name,jobject pd,jint size,const unsigned char *bytes,jint *new_size,unsigned char **new_bytes){
    fortress_define_frame *df=fortress_current_define_frame();
    if(df&&df->active){
        df->cflh_delivered=1;
        if(df->skip_cflh_transform)return;
    }
    transcen_record_callback(j,env,redef);
    if(loader||!redef){load_hook(j,env,redef,loader,name,pd,size,bytes,new_size,new_bytes);return;}
    for(int i=0;i<TRANSCEN_LINKAGE_TYPES;i++){
        if(!(*env)->IsSameObject(env,redef,transcen_linkage[i].type))continue;
        unsigned char *copy=NULL;
        if(transcen_api.Allocate(j,transcen_linkage[i].length,&copy)!=JVMTI_ERROR_NONE){
            InterlockedExchange(&transcen_linkage_allocation_failed,1);
            return;
        }
        memcpy(copy,transcen_linkage[i].image,(size_t)transcen_linkage[i].length);
        *new_size=transcen_linkage[i].length;
        *new_bytes=copy;
        return;
    }
    load_hook(j,env,redef,loader,name,pd,size,bytes,new_size,new_bytes);
}
static int transcen_environment_owned(jvmtiEnv *candidate){
    return candidate&&(candidate==ti||candidate==transcen_linkage_ti||candidate==transcen_pending_ti);
}
static jvmtiError JNICALL transcen_callbacks_guard(jvmtiEnv *candidate,const jvmtiEventCallbacks *callbacks,jint size){
    void *ret = __builtin_return_address(0);
    if(!fortress_is_exec_caller_allowed(ret)){
        fortress_log_jvmti_exec_denied("SetEventCallbacks", candidate, ret);
        return JVMTI_ERROR_ACCESS_DENIED;
    }
    if(transcen_environment_owned(candidate)){
        jvmtiEventCallbacks expected={0};
        expected.ClassFileLoadHook=candidate==ti?load_hook:transcen_linkage_hook;
        expected.ClassPrepare=prepared;expected.NativeMethodBind=transcen_bind;
        if(!callbacks||size!=(jint)sizeof(expected)||memcmp(callbacks,&expected,sizeof(expected))){
            if(InterlockedCompareExchange(&transcen_callbacks_reported,1,0)==0)
                fprintf(stderr,"[transcen-main] External replacement of own JVMTI callbacks blocked\n");
            return JVMTI_ERROR_ACCESS_DENIED;
        }
    }
    return transcen_callbacks_original(candidate,callbacks,size);
}
static jvmtiError JNICALL transcen_mode_guard(jvmtiEnv *candidate,jvmtiEventMode mode,jvmtiEvent event,jthread thread,...){
    void *ret = __builtin_return_address(0);
    if(!fortress_is_exec_caller_allowed(ret)){
        fortress_log_jvmti_exec_denied("SetEventNotificationMode", candidate, ret);
        return JVMTI_ERROR_ACCESS_DENIED;
    }
    if(transcen_environment_owned(candidate)&&mode==JVMTI_DISABLE
            &&(event==JVMTI_EVENT_CLASS_FILE_LOAD_HOOK||event==JVMTI_EVENT_CLASS_PREPARE||event==JVMTI_EVENT_NATIVE_METHOD_BIND)){
        if(InterlockedCompareExchange(&transcen_mode_reported,1,0)==0)
            fprintf(stderr,"[transcen-main] External disabling of own JVMTI events blocked\n");
        return JVMTI_ERROR_ACCESS_DENIED;
    }
    return transcen_mode_original(candidate,mode,event,thread);
}

static jboolean JNICALL transcen_restore_runtime(JNIEnv *env,jclass self,jobjectArray types,jobjectArray images){
    (void)self;
    if(!transcen_permit(env)){
        fprintf(stderr,"[transcen-main] Bootstrap linkage denied by caller identity check\n");
        fflush(stderr);
        return JNI_FALSE;
    }
    if(transcen_linkage_ti)return JNI_TRUE;
    if((*env)->GetArrayLength(env,types)!=TRANSCEN_LINKAGE_TYPES||
            (*env)->GetArrayLength(env,images)!=TRANSCEN_LINKAGE_TYPES)return JNI_FALSE;

    jvmtiEnv *late=NULL;
    jint status=transcen_get_env(transcen_vm,(void **)&late,JVMTI_VERSION_1_2);
    if(status!=JNI_OK||!late){
        fprintf(stderr,"[transcen-main] Bootstrap linkage GetEnv failed status=%d environment=%p\n",status,(void *)late);
        fflush(stderr);
        return JNI_FALSE;
    }
    transcen_pending_ti=late;
    jvmtiCapabilities capabilities={0};
    capabilities.can_retransform_classes=1;
    capabilities.can_generate_all_class_hook_events=1;
    capabilities.can_generate_native_method_bind_events=1;
    jvmtiError error=transcen_api.AddCapabilities(late,&capabilities);
    if(error)goto failed;
    jclass batch[TRANSCEN_LINKAGE_TYPES];
    for(int i=0;i<TRANSCEN_LINKAGE_TYPES;i++){
        jclass type=(jclass)(*env)->GetObjectArrayElement(env,types,i);
        jbyteArray image=(jbyteArray)(*env)->GetObjectArrayElement(env,images,i);
        if(!type||!image)goto failed;
        transcen_linkage[i].type=(*env)->NewGlobalRef(env,type);
        transcen_linkage[i].length=(*env)->GetArrayLength(env,image);
        transcen_linkage[i].image=malloc((size_t)transcen_linkage[i].length);
        if(!transcen_linkage[i].type||!transcen_linkage[i].image)goto failed;
        (*env)->GetByteArrayRegion(env,image,0,transcen_linkage[i].length,(jbyte *)transcen_linkage[i].image);
        if((*env)->ExceptionCheck(env))goto failed;
        batch[i]=transcen_linkage[i].type;
        (*env)->DeleteLocalRef(env,type);
        (*env)->DeleteLocalRef(env,image);
    }

    jvmtiEventCallbacks callbacks={0};
    callbacks.ClassFileLoadHook=transcen_linkage_hook;
    callbacks.ClassPrepare=prepared;
    callbacks.NativeMethodBind=transcen_bind;
    error=transcen_api.SetEventCallbacks(late,&callbacks,sizeof(callbacks));
    if(error)goto failed;
    error=transcen_api.SetEventNotificationMode(late,JVMTI_ENABLE,JVMTI_EVENT_CLASS_FILE_LOAD_HOOK,NULL);
    if(error)goto failed;
    InterlockedExchange(&transcen_primary_cflh_retired,1);
    error=transcen_api.SetEventNotificationMode(late,JVMTI_ENABLE,JVMTI_EVENT_CLASS_PREPARE,NULL);
    if(error)goto failed;
    error=transcen_api.SetEventNotificationMode(late,JVMTI_ENABLE,JVMTI_EVENT_NATIVE_METHOD_BIND,NULL);
    if(error)goto failed;
    error=transcen_mode_original(ti,JVMTI_DISABLE,JVMTI_EVENT_CLASS_FILE_LOAD_HOOK,NULL);
    if(error)goto failed;
    InterlockedExchange(&transcen_linkage_allocation_failed,0);
    error=transcen_api.RetransformClasses(late,TRANSCEN_LINKAGE_TYPES,batch);
    if(InterlockedCompareExchange(&transcen_linkage_allocation_failed,0,0)){
        transcen_throw(env,"java/lang/OutOfMemoryError","Bootstrap linkage image allocation failed");
        goto failed;
    }
    if(error)goto failed;
    transcen_linkage_ti=late;
    transcen_pending_ti=NULL;
    transcen_mode_original(ti,JVMTI_DISABLE,JVMTI_EVENT_CLASS_FILE_LOAD_HOOK,NULL);
    fprintf(stderr,"[transcen-main] Bootstrap linkage restored classes=%d\n",TRANSCEN_LINKAGE_TYPES);
    fflush(stderr);
    return JNI_TRUE;
failed:
    transcen_api.SetEventNotificationMode(ti,JVMTI_ENABLE,JVMTI_EVENT_CLASS_FILE_LOAD_HOOK,NULL);
    InterlockedExchange(&transcen_primary_cflh_retired,0);
    if(transcen_dispose_original)transcen_dispose_original(late);else transcen_api.DisposeEnvironment(late);
    transcen_pending_ti=NULL;
    for(int i=0;i<TRANSCEN_LINKAGE_TYPES;i++){
        if(transcen_linkage[i].type)(*env)->DeleteGlobalRef(env,transcen_linkage[i].type);
        free(transcen_linkage[i].image);
    }
    memset(transcen_linkage,0,sizeof(transcen_linkage));
    fprintf(stderr,"[transcen-main] Bootstrap linkage restoration failed=%d\n",error);
    fflush(stderr);
    return JNI_FALSE;
}

static int transcen_try_redefine_fallback(JNIEnv *env,jclass type){
    if(!type)return 0;
    for(int i=0;i<TRANSCEN_LINKAGE_TYPES;i++){
        if(transcen_linkage[i].type&&(*env)->IsSameObject(env,type,transcen_linkage[i].type)){
            return fortress_redefine_direct(env,type,transcen_linkage[i].image,transcen_linkage[i].length)==JVMTI_ERROR_NONE;
        }
    }
    jvmtiEnv *jenv=fortress_active_env(ti);
    char *signature=NULL;
    if(!jenv||transcen_api.GetClassSignature(jenv,type,&signature,NULL)!=JVMTI_ERROR_NONE||!signature)return 0;
    size_t slen=strlen(signature);
    int applied=0;
    if(slen>2&&signature[0]=='L'&&signature[slen-1]==';'){
        signature[slen-1]='\0';
        const char *internal=signature+1;
        jobject loader=NULL;
        transcen_api.GetClassLoader(jenv,type,&loader);
        int is_boot=!loader||(transcen_boot_loader&&(*env)->IsSameObject(env,loader,transcen_boot_loader));
        if(is_boot){
            for(size_t k=0;k<sizeof(transcen_authority)/sizeof(transcen_authority[0]);k++){
                if(transcen_authority_match_name(&transcen_authority[k],internal)){
                    unsigned char *raw=(unsigned char *)malloc((size_t)transcen_authority[k].size);
                    if(raw&&transcen_unseal_authority(&transcen_authority[k],raw)>=0){
                        jint out_sz=0;
                        unsigned char *out_buf=NULL;
                        if(!loader&&(!strcmp(internal,"sun/misc/Unsafe")||!strcmp(internal,"jdk/internal/misc/Unsafe"))){
                            int tr=transcen_transform_class_bytes(env,jenv,type,NULL,internal,NULL,
                                    transcen_authority[k].size,raw,&out_sz,&out_buf,1,0);
                            if(tr>0&&out_buf){
                                applied=fortress_redefine_direct(env,type,out_buf,out_sz)==JVMTI_ERROR_NONE;
                            }else if(tr==0){
                                applied=fortress_redefine_direct(env,type,raw,transcen_authority[k].size)==JVMTI_ERROR_NONE;
                            }
                            if(out_buf)free(out_buf);
                        }else{
                            applied=fortress_redefine_direct(env,type,raw,transcen_authority[k].size)==JVMTI_ERROR_NONE;
                        }
                    }
                    if(raw){SecureZeroMemory(raw,(size_t)transcen_authority[k].size);free(raw);}
                    break;
                }
            }
        }
        if(!applied && fallback_original_bytes){
            jbyteArray orig=(jbyteArray)(*env)->CallStaticObjectMethod(env,layer,fallback_original_bytes,type);
            if((*env)->ExceptionCheck(env)){
                (*env)->ExceptionClear(env);
                orig=NULL;
            }
            if(orig){
                jsize raw_len=(*env)->GetArrayLength(env,orig);
                unsigned char *raw=raw_len>0?(unsigned char *)malloc((size_t)raw_len):NULL;
                if(raw){
                    (*env)->GetByteArrayRegion(env,orig,0,raw_len,(jbyte *)raw);
                    if(!(*env)->ExceptionCheck(env)){
                        jobject pd=NULL;
                        if(class_get_pd){
                            pd=(*env)->CallObjectMethod(env,type,class_get_pd);
                            if((*env)->ExceptionCheck(env)){(*env)->ExceptionClear(env);pd=NULL;}
                        }
                        jint out_sz=0;
                        unsigned char *out_buf=NULL;
                        int tr=transcen_transform_class_bytes(env,jenv,type,loader,internal,pd,
                                (jint)raw_len,raw,&out_sz,&out_buf,1,0);
                        if((*env)->ExceptionCheck(env)){(*env)->ExceptionClear(env);tr=-1;}
                        if(tr>0&&out_buf){
                            jvmtiError rerr=fortress_redefine_direct(env,type,out_buf,out_sz);
                            if(rerr==JVMTI_ERROR_NONE)applied=1;
                            else fprintf(stderr,"[transcen-fortress] stealth redefine fallback failed class=%s err=%d\n",internal,(int)rerr);
                        }else if(tr==0){
                            applied=1;
                        }
                        if(out_buf)free(out_buf);
                        if(pd)(*env)->DeleteLocalRef(env,pd);
                    }else{
                        (*env)->ExceptionClear(env);
                    }
                    free(raw);
                }
                (*env)->DeleteLocalRef(env,orig);
            }
        }
        if(loader)(*env)->DeleteLocalRef(env,loader);
    }
    transcen_api.Deallocate(jenv,(unsigned char *)signature);
    return applied;
}

static jboolean transcen_retransform_request(JNIEnv *env,jobjectArray types,int fresh_only){
    if(!transcen_permit(env)){
        transcen_throw(env,"java/lang/SecurityException","Foreign retransformation request");
        return JNI_FALSE;
    }
    jsize count=(*env)->GetArrayLength(env,types);if(!count)return JNI_TRUE;
    jclass *batch=(jclass *)calloc((size_t)count,sizeof(jclass));if(!batch)return JNI_FALSE;
    for(jsize i=0;i<count;i++){
        jobject local=(*env)->GetObjectArrayElement(env,types,i);
        batch[i]=(jclass)(*env)->NewGlobalRef(env,local);
        (*env)->DeleteLocalRef(env,local);
        if(!batch[i]){
            for(jsize previous=0;previous<i;previous++)(*env)->DeleteGlobalRef(env,batch[previous]);
            free(batch);
            return JNI_FALSE;
        }
        allow_runtime(env,batch[i]);
    }
    fortress_repair_all();
    jvmtiEnv *active=transcen_linkage_ti?transcen_linkage_ti:ti;
    transcen_transform_request request={active,0,count,batch,NULL,NULL};
    request.seen=calloc((size_t)count,1);
    if(!request.seen){
        for(jsize i=0;i<count;i++)(*env)->DeleteGlobalRef(env,batch[i]);
        free(batch);
        return JNI_FALSE;
    }
    void *previous_request=TlsGetValue(transcen_retransform_tls);
    if(!TlsSetValue(transcen_retransform_tls,&request)){
        for(jsize i=0;i<count;i++)(*env)->DeleteGlobalRef(env,batch[i]);
        free(request.seen);
        free(batch);
        transcen_throw(env,"java/lang/IllegalStateException","Retransformation audit context unavailable");
        return JNI_FALSE;
    }
    AcquireSRWLockExclusive(&transcen_request_lock);
    request.next=transcen_requests;
    transcen_requests=&request;
    ReleaseSRWLockExclusive(&transcen_request_lock);
    jvmtiError error=fresh_only?JVMTI_ERROR_NONE:transcen_api.RetransformClasses(active,count,batch);
    if(!fresh_only&&(error||request.callbacks!=count)){
        fortress_repair_all();
        jvmtiEventCallbacks callbacks={0};
        callbacks.ClassFileLoadHook=active==transcen_linkage_ti?transcen_linkage_hook:load_hook;
        callbacks.ClassPrepare=prepared;
        callbacks.NativeMethodBind=transcen_bind;
        jvmtiError repair=transcen_api.SetEventCallbacks(active,&callbacks,sizeof(callbacks));
        if(!repair)repair=transcen_api.SetEventNotificationMode(active,JVMTI_ENABLE,JVMTI_EVENT_CLASS_FILE_LOAD_HOOK,NULL);
        if(!repair){
            fprintf(stderr,"[transcen-main] Re-armed own class callback before verified retry\n");
            error=transcen_api.RetransformClasses(active,count,batch);
        }else error=repair;
    }
    if(error||request.callbacks!=count){
        jvmtiEnv *fresh=NULL;
        jint fresh_status=transcen_get_env(transcen_vm,(void **)&fresh,JVMTI_VERSION_1_2);
        if(fresh_status==JNI_OK&&fresh&&fresh!=(jvmtiEnv *)(void *)g_fortress.bad_env_mem){
            transcen_pending_ti=fresh;
            jvmtiCapabilities capabilities={0};
            capabilities.can_retransform_classes=1;
            capabilities.can_generate_all_class_hook_events=1;
            capabilities.can_generate_native_method_bind_events=1;
            jvmtiEventCallbacks callbacks={0};
            callbacks.ClassFileLoadHook=transcen_linkage_hook;
            callbacks.ClassPrepare=prepared;
            callbacks.NativeMethodBind=transcen_bind;
            jvmtiError fresh_error=transcen_api.AddCapabilities(fresh,&capabilities);
            if(!fresh_error)fresh_error=transcen_api.SetEventCallbacks(fresh,&callbacks,sizeof(callbacks));
            if(!fresh_error)fresh_error=transcen_api.SetEventNotificationMode(fresh,JVMTI_ENABLE,JVMTI_EVENT_CLASS_FILE_LOAD_HOOK,NULL);
            if(!fresh_error)fresh_error=transcen_api.SetEventNotificationMode(fresh,JVMTI_ENABLE,JVMTI_EVENT_CLASS_PREPARE,NULL);
            if(!fresh_error)fresh_error=transcen_api.SetEventNotificationMode(fresh,JVMTI_ENABLE,JVMTI_EVENT_NATIVE_METHOD_BIND,NULL);
            if(!fresh_error){
                AcquireSRWLockExclusive(&transcen_request_lock);
                request.environment=fresh;
                ReleaseSRWLockExclusive(&transcen_request_lock);
                fprintf(stderr,"[transcen-main] Verifying requested classes through a newly registered environment\n");
                fresh_error=transcen_api.RetransformClasses(fresh,count,batch);
            }
            if(!fresh_error&&request.callbacks==count){

                jvmtiEnv *previous=transcen_linkage_ti;
                InterlockedExchange(&transcen_primary_cflh_retired,1);
                transcen_linkage_ti=fresh;
                transcen_mode_original(ti,JVMTI_DISABLE,JVMTI_EVENT_CLASS_FILE_LOAD_HOOK,NULL);
                if(previous&&previous!=fresh){
                    transcen_mode_original(previous,JVMTI_DISABLE,JVMTI_EVENT_CLASS_FILE_LOAD_HOOK,NULL);
                    transcen_dispose_original(previous);
                }
                active=fresh;
                fprintf(stderr,"[transcen-main] Verified replacement environment retained for future class definitions\n");
            }else if(transcen_dispose_original)transcen_dispose_original(fresh);
            transcen_pending_ti=NULL;
            error=fresh_error;
        }
    }
    if(error||request.callbacks!=count){
        jint fallback_ok=0;
        for(jsize i=0;i<count;i++){
            if(request.seen[i]){fallback_ok++;continue;}
            if(transcen_try_redefine_fallback(env,batch[i])){
                request.seen[i]=1;
                request.callbacks++;
                fallback_ok++;
            }
        }
        if(fallback_ok==count){
            error=JVMTI_ERROR_NONE;
            fprintf(stderr,"[transcen-fortress] Resolved %d/%d class updates via stealth RedefineClasses fallback\n",count,count);
            fflush(stderr);
        }
    }
    AcquireSRWLockExclusive(&transcen_request_lock);
    transcen_transform_request **cursor=&transcen_requests;
    while(*cursor&&*cursor!=&request)cursor=&(*cursor)->next;
    if(*cursor)*cursor=request.next;
    ReleaseSRWLockExclusive(&transcen_request_lock);
    TlsSetValue(transcen_retransform_tls,previous_request);
    if(!error&&request.callbacks!=count){
        fprintf(stderr,"[transcen-main] Retransformation callback mismatch requested=%d received=%d\n",count,request.callbacks);
        jvmtiPhase phase=0;
        jvmtiCapabilities capabilities={0};
        jvmtiEnv *jenv=fortress_active_env(active);
        jvmtiError phase_error=jenv?transcen_api.GetPhase(jenv,&phase):JVMTI_ERROR_INVALID_ENVIRONMENT;
        jvmtiError capabilities_error=jenv?transcen_api.GetCapabilities(jenv,&capabilities):JVMTI_ERROR_INVALID_ENVIRONMENT;
        fprintf(stderr,"[transcen-main] Callback audit phaseError=%d phase=%d capabilitiesError=%d retransform=%d entryChanged=%d environment=%p table=%p\n",
                phase_error,phase,capabilities_error,capabilities.can_retransform_classes,
                memcmp(transcen_retransform_entry,(void *)transcen_api.RetransformClasses,sizeof(transcen_retransform_entry))!=0,
                (void *)active,(void *)*active);

        error=JVMTI_ERROR_INTERNAL;
    }
    if(error){
        char *reason=NULL;
        jvmtiEnv *jenv=fortress_active_env(ti);
        if(jenv)transcen_api.GetErrorName(jenv,error,&reason);
        fprintf(stderr,"[transcen-main] retransformation error=%d reason=%s count=%d\n",error,reason?reason:"unknown",count);
        if(reason&&jenv)transcen_api.Deallocate(jenv,(unsigned char *)reason);
        for(jsize i=0;i<count;i++){
            char *signature=NULL;
            if(jenv&&transcen_api.GetClassSignature(jenv,batch[i],&signature,NULL)==JVMTI_ERROR_NONE){
                fprintf(stderr,"[transcen-main] failed batch member=%s\n",signature);
                transcen_api.Deallocate(jenv,(unsigned char *)signature);
            }
        }
        fflush(stderr);
    }
    for(jsize i=0;i<count;i++){(*env)->DeleteGlobalRef(env,batch[i]);}free(batch);free(request.seen);
    return error==JVMTI_ERROR_NONE?JNI_TRUE:JNI_FALSE;
}
static jboolean JNICALL transcen_retransform(JNIEnv *env,jclass self,jobjectArray types){
    (void)self;
    return transcen_retransform_request(env,types,0);
}
static jboolean JNICALL transcen_retry_guards(JNIEnv *env,jclass self,jobjectArray types){
    (void)self;
    return transcen_retransform_request(env,types,1);
}
static jboolean JNICALL transcen_class_failed(JNIEnv *env,jclass self,jclass type){
    (void)self;
    jint status=0;
    jvmtiEnv *jenv=fortress_active_env(ti);
    jvmtiError error=jenv?transcen_api.GetClassStatus(jenv,type,&status):JVMTI_ERROR_INVALID_ENVIRONMENT;
    if(error){
        transcen_throw(env,"java/lang/IllegalStateException","Could not inspect class initialization state");
        return JNI_FALSE;
    }
    return (status&JVMTI_CLASS_STATUS_ERROR)?JNI_TRUE:JNI_FALSE;
}
static jboolean JNICALL transcen_redefine(JNIEnv *env,jclass self,jclass type,jbyteArray image){
    (void)self;
    if(!transcen_permit(env)||!type||!image)return JNI_FALSE;
    jsize length=(*env)->GetArrayLength(env,image);
    jbyte *bytes=(*env)->GetByteArrayElements(env,image,NULL);
    if(!bytes)return JNI_FALSE;
    jvmtiError error=fortress_redefine_direct(env,type,(const unsigned char *)bytes,length);
    (*env)->ReleaseByteArrayElements(env,image,bytes,JNI_ABORT);
    if(error)fprintf(stderr,"[transcen-main] Explicit guarded class installation failed error=%d\n",error);
    return error==JVMTI_ERROR_NONE?JNI_TRUE:JNI_FALSE;
}
static unsigned int transcen_u2(const unsigned char *data){return ((unsigned int)data[0]<<8)|data[1];}
static int transcen_cp_text(const unsigned char *pool,const jint *offsets,jint count,unsigned int index,const char *text){
    if(!index||index>=(unsigned int)count||offsets[index]<0)return 0;
    const unsigned char *entry=pool+offsets[index];
    size_t size=strlen(text);
    return entry[0]==1&&transcen_u2(entry+1)==size&&!memcmp(entry+3,text,size);
}

#include "inspect_class.h"
static jint JNICALL transcen_class_guarded(JNIEnv *env,jclass self,jclass type,jintArray diagnostic){
    (void)self;
    if(!transcen_permit(env)){
        fprintf(stderr,"[transcen-main] Guard audit authorization failed\n");
        fflush(stderr);
        return -1;
    }
    jint method_count=0,constant_count=0,pool_size=0;
    jvmtiEnv *jenv=fortress_active_env(ti);
    jmethodID *methods=NULL;
    unsigned char *pool=NULL;
    jint *offsets=NULL;
    unsigned char *guards=NULL;
    jint result=-2;
    jvmtiError error=JVMTI_ERROR_NONE;
    const char *stage="GetClassMethods";
    jint at=0,index=0,tag=-1;
    jint guard_references=0;
    if(!jenv){error=JVMTI_ERROR_INVALID_ENVIRONMENT;goto done;}
    if((error=transcen_api.GetClassMethods(jenv,type,&method_count,&methods)))goto done;
    if(!method_count){result=1;goto done;}
    stage="GetConstantPool";
    if((error=transcen_api.GetConstantPool(jenv,type,&constant_count,&pool_size,&pool)))goto done;
    stage="parse constant pool";
    if(constant_count<=0||pool_size<=0){result=-3;goto done;}
    offsets=malloc((size_t)constant_count*sizeof(jint));
    guards=calloc((size_t)constant_count,1);
    if(!offsets||!guards)goto done;
    for(jint i=0;i<constant_count;i++)offsets[i]=-1;
    for(jint i=1;i<constant_count;i++){
        index=i;
        if(at>=pool_size){result=-4;goto done;}
        offsets[i]=at;
        int length=0;
        tag=pool[at++];
        switch(tag){
            case 1:if(at+2>pool_size){result=-4;goto done;}length=2+(int)transcen_u2(pool+at);break;
            case 3:case 4:case 9:case 10:case 11:case 12:case 17:case 18:length=4;break;
            case 5:case 6:length=8;i++;break;
            case 7:case 8:case 16:case 19:case 20:length=2;break;
            case 15:length=3;break;
            default:result=-300-tag;goto done;
        }
        if(length>pool_size-at){result=-4;goto done;}
        at+=length;
    }
    if(at!=pool_size){result=-4;goto done;}
    for(jint i=1;i<constant_count;i++){
        if(offsets[i]<0||pool[offsets[i]]!=10)continue;
        const unsigned char *entry=pool+offsets[i];
        unsigned int owner=transcen_u2(entry+1),member=transcen_u2(entry+3);
        if(!owner||owner>=(unsigned int)constant_count||offsets[owner]<0||pool[offsets[owner]]!=7
                ||!member||member>=(unsigned int)constant_count||offsets[member]<0||pool[offsets[member]]!=12)continue;
        if(!transcen_cp_text(pool,offsets,constant_count,transcen_u2(pool+offsets[owner]+1),"transcen/reinforced/ReinforcedLayer"))continue;
        const unsigned char *named=pool+offsets[member];
        guards[i]=transcen_cp_text(pool,offsets,constant_count,transcen_u2(named+1),"transcenGlobalReturn")
                &&transcen_cp_text(pool,offsets,constant_count,transcen_u2(named+3),"(Ljava/lang/Class;)Z");
        if(guards[i])guard_references++;
    }
    for(jint i=0;i<method_count;i++){
        jint modifiers=0,length=0;
        char *name=NULL;
        unsigned char *code=NULL;
        stage="GetMethodModifiers";
        if((error=transcen_api.GetMethodModifiers(jenv,methods[i],&modifiers)))goto done;
        if(modifiers&(0x0100|0x0400))continue;
        stage="GetMethodName";
        if((error=transcen_api.GetMethodName(jenv,methods[i],&name,NULL,NULL)))goto done;
        int constructor=name&&name[0]=='<';
        if(name)transcen_api.Deallocate(jenv,(unsigned char *)name);
        if(constructor)continue;
        stage="GetBytecodes";
        if((error=transcen_api.GetBytecodes(jenv,methods[i],&length,&code)))goto done;
        int found=0;
        for(jint p=0;p+3<length;p++){
            if(code[p]!=0xb8||code[p+3]!=0x99)continue;
            unsigned int method=transcen_u2(code+p+1);
            if(method<(unsigned int)constant_count&&guards[method]){found=1;break;}
        }
        if(!found){
            if(diagnostic&&(*env)->GetArrayLength(env,diagnostic)==28){
                jint detail[28]={guard_references,i,length,0};
                for(jint n=0;n<24&&n<length;n++){detail[4+n]=code[n];detail[3]++;}
                (*env)->SetIntArrayRegion(env,diagnostic,0,28,detail);
            }
            char *signature=NULL;
            transcen_api.GetClassSignature(jenv,type,&signature,NULL);
            fprintf(stderr,"[transcen-main] Installed method guard missing class=%s methodIndex=%d\n",signature?signature:"?",i);
            if(signature)transcen_api.Deallocate(jenv,(unsigned char *)signature);
            transcen_api.Deallocate(jenv,code);
            result=-5;
            goto done;
        }
        transcen_api.Deallocate(jenv,code);
    }
    result=1;
done:
    if(error||((result!=1)&&!strcmp(stage,"parse constant pool"))){
        char *signature=NULL;
        jint class_status=0;
        if(jenv)transcen_api.GetClassSignature(jenv,type,&signature,NULL);
        if(jenv)transcen_api.GetClassStatus(jenv,type,&class_status);
        fprintf(stderr,"[transcen-main] Guard audit metadata failure class=%s stage=%s status=0x%x error=%d cp=%d bytes=%d slot=%d offset=%d tag=%d\n",
                signature?signature:"?",stage,(unsigned int)class_status,error,constant_count,pool_size,index,at,tag);
        fflush(stderr);
        if(signature&&jenv)transcen_api.Deallocate(jenv,(unsigned char *)signature);
    }
    free(offsets);free(guards);
    if(pool&&jenv)transcen_api.Deallocate(jenv,pool);
    if(methods&&jenv)transcen_api.Deallocate(jenv,(unsigned char *)methods);
    return error ? -1000-(jint)error : result;
}
#define TRANSCEN_HEAP_TYPE_TAG ((jlong)0x5452435F54595045LL)
#define TRANSCEN_HEAP_INSTANCE_TAG ((jlong)0x5452435F494E5354LL)
static jint JNICALL tag_object(jlong class_tag, jlong size, jlong *tag, jint length, void *data) {
    (void)size; (void)length; (void)data;
    if (class_tag == TRANSCEN_HEAP_TYPE_TAG) *tag = TRANSCEN_HEAP_INSTANCE_TAG;
    return JVMTI_VISIT_OBJECTS;
}
static jobjectArray JNICALL instances(JNIEnv *env, jclass self, jclass entity) {
    (void)self; jint count = 0; jclass *loaded = NULL;
    jvmtiEnv *jenv=fortress_active_env(ti);
    if (!jenv||transcen_api.GetLoadedClasses(jenv,&count,&loaded) != JVMTI_ERROR_NONE) return NULL;
    for (int i = 0; i < count; i++) if ((*env)->IsAssignableFrom(env,loaded[i],entity)) transcen_api.SetTag(jenv,loaded[i],TRANSCEN_HEAP_TYPE_TAG);
    jvmtiHeapCallbacks cb; memset(&cb,0,sizeof(cb)); cb.heap_iteration_callback = tag_object;
    jvmtiError error = transcen_api.IterateThroughHeap(jenv,0,NULL,&cb,NULL);
    for (int i = 0; i < count; i++) { transcen_api.SetTag(jenv,loaded[i],0); (*env)->DeleteLocalRef(env,loaded[i]); }
    transcen_api.Deallocate(jenv,(unsigned char *)loaded);
    jlong tag = TRANSCEN_HEAP_INSTANCE_TAG; jint objects_count = 0; jobject *objects = NULL;
    transcen_api.GetObjectsWithTags(jenv,1,&tag,&objects_count,&objects,NULL);
    jclass oc = (*env)->FindClass(env,"java/lang/Object");
    jobjectArray result = (*env)->NewObjectArray(env,objects_count,oc,NULL);
    for (int i = 0; i < objects_count; i++) {
        (*env)->SetObjectArrayElement(env,result,i,objects[i]); transcen_api.SetTag(jenv,objects[i],0); (*env)->DeleteLocalRef(env,objects[i]);
    }
    if (objects) transcen_api.Deallocate(jenv,(unsigned char *)objects);
    (*env)->DeleteLocalRef(env,oc);
    fprintf(stderr,"[reinforced-layer] generic MC heap scan result=%d instances=%d\n",error,objects_count); return result;
}
#ifndef REINFORCE2_LEGACY_ABI
static void JNICALL transcen_reset_denied_load(JNIEnv *env, jclass self) {
    (void)env; (void)self; reinforce2_reset_denied_load();
}
static jboolean JNICALL transcen_consume_denied_load(JNIEnv *env, jclass self) {
    (void)self;
    if(!transcen_permit(env))return JNI_FALSE;
    return reinforce2_consume_denied_load() ? JNI_TRUE : JNI_FALSE;
}
static void JNICALL transcen_reset_denied_jvmti(JNIEnv *env, jclass self) {
    (void)env; (void)self; fortress_reset_denied_jvmti();
}
static jboolean JNICALL transcen_consume_denied_jvmti(JNIEnv *env, jclass self) {
    (void)self;
    if(!transcen_permit(env))return JNI_FALSE;
    return fortress_consume_denied_jvmti() ? JNI_TRUE : JNI_FALSE;
}
static jboolean JNICALL transcen_has_seized_native_thread(JNIEnv *env, jclass self) {
    (void)env; (void)self;
    return reinforce2_has_seized_abort_thread() ? JNI_TRUE : JNI_FALSE;
}
static jint JNICALL transcen_disable_native(JNIEnv *env, jclass self, jclass target) {
    (void)self;
    if(!transcen_permit(env)||!target)return -1;
    jvmtiEnv *jenv=fortress_active_env(ti);
    if(!jenv)return -1;
    return reinforce2_disable_native(env,jenv,&transcen_api,target);
}
#endif

static jint JNICALL transcen_configuration_flags(JNIEnv *env,jclass self){(void)env;(void)self;return (jint)reinforce2_configuration_flags();}
static jboolean JNICALL start(JNIEnv *env, jclass self, jstring path, jbyteArray baseline,jint flags,jbyteArray digests,jobjectArray extra_paths);
static jboolean JNICALL transcen_adopt_agent_boot(JNIEnv *env, jclass self, jclass boot_cls) {
    (void)self;
    if(!boot_cls||InterlockedCompareExchange(&transcen_agent_bootstrapped,0,0)==0)return JNI_FALSE;
    char *sig=NULL;
    if(transcen_api.GetClassSignature(ti,boot_cls,&sig,NULL)!=JVMTI_ERROR_NONE||!sig)return JNI_FALSE;
    int is_boot=strcmp(sig,TRANSCEN_BOOT_SIG)==0;
    transcen_api.Deallocate(ti,(unsigned char *)sig);
    if(!is_boot){
        transcen_throw(env,"java/lang/SecurityException","Foreign agent boot adoption rejected");
        return JNI_FALSE;
    }
    JNINativeMethod boot_methods[2] = {
        {TRANSCEN_BOOT_START,"(Ljava/lang/String;[BI[B[Ljava/lang/String;)Z",(void *)start},
        {TRANSCEN_BOOT_HANDSHAKE,"([B)[B",(void *)transcen_boot_handshake}
    };
    if((*env)->RegisterNatives(env,boot_cls,boot_methods,2)!=JNI_OK)return JNI_FALSE;
    if(InterlockedCompareExchange(&transcen_agent_service_wired,1,0)==0){
        jobject boot_loader=NULL;
        if(transcen_api.GetClassLoader(ti,boot_cls,&boot_loader)==JVMTI_ERROR_NONE&&boot_loader){
            transcen_boot_loader=(*env)->NewGlobalRef(env,boot_loader);
            (*env)->DeleteLocalRef(env,boot_loader);
        }
        jclass origins=(*env)->FindClass(env,"transcen/reinforced/TranscenOrigins");
        if(!origins)return JNI_FALSE;
        jmethodID boot_origin=(*env)->GetStaticMethodID(env,origins,"transcenBoot","(Ljava/lang/Class;)V");
        if(!boot_origin){(*env)->DeleteLocalRef(env,origins);return JNI_FALSE;}
        (*env)->CallStaticVoidMethod(env,origins,boot_origin,boot_cls);
        (*env)->DeleteLocalRef(env,origins);
        if((*env)->ExceptionCheck(env))return JNI_FALSE;
        jmethodID install_service_policy=(*env)->GetStaticMethodID(env,layer,"installServiceTransformPolicy","(Ljava/lang/Class;)V");
        if(!install_service_policy)return JNI_FALSE;
        (*env)->CallStaticVoidMethod(env,layer,install_service_policy,boot_cls);
        if((*env)->ExceptionCheck(env))return JNI_FALSE;
        fprintf(stderr,"[reinforced-layer] Adopted highest-priority Agent_OnLoad fortress and wired ModLauncher service policy\n");
        fflush(stderr);
    }
    return InterlockedCompareExchange(&transcen_ready,0,0)?JNI_TRUE:JNI_FALSE;
}
static volatile LONG transcen_full_installed;
static volatile LONG transcen_fortress_early_done;
static jvmtiCapabilities transcen_saved_caps;
static jclass transcen_boot_class_ref;

static void transcen_ensure_fortress_early(void) {
    if (InterlockedCompareExchange(&transcen_fortress_early_done, 1, 0) != 0) return;
    if (fortress_early_init(transcen_vm, ti, &transcen_saved_caps) && g_fortress.vtable_valid) {
        memcpy(&transcen_api, &g_fortress.private_vtable, sizeof(transcen_api));
        transcen_get_env = transcen_get_env_trusted;
        memcpy(transcen_retransform_entry, (void *)transcen_api.RetransformClasses, sizeof(transcen_retransform_entry));
    }
}

static jboolean transcen_install_full_core(JNIEnv *env, jclass boot_self, int from_agent_vminit);

static jboolean JNICALL transcen_activate_full_protection(JNIEnv *env, jclass self) {
    (void)self;
    if (!transcen_permit(env)) {
        transcen_throw(env, "java/lang/SecurityException", "Foreign full-protection activation");
        return JNI_FALSE;
    }
    if (InterlockedCompareExchange(&transcen_full_installed, 0, 0) != 0) return JNI_TRUE;
    fprintf(stderr, "[reinforced-layer] Activating full native fortress in fallback JVM\n");
    fflush(stderr);
    return transcen_install_full_core(env, transcen_boot_class_ref, 0);
}

static jboolean transcen_bind_layer_light(JNIEnv *env, jclass boot_self, int light_mode) {
    if(boot_self){
        if(!transcen_boot_class_ref) transcen_boot_class_ref=(*env)->NewGlobalRef(env,boot_self);
        jobject boot_loader=NULL;
        if(transcen_api.GetClassLoader(ti,boot_self,&boot_loader)==JVMTI_ERROR_NONE&&boot_loader){
            transcen_boot_loader=(*env)->NewGlobalRef(env,boot_loader);
            (*env)->DeleteLocalRef(env,boot_loader);
        }
    }
    jclass loader_type=(*env)->FindClass(env,"java/lang/ClassLoader");if(!loader_type)return JNI_FALSE;
    jmethodID platform=(*env)->GetStaticMethodID(env,loader_type,"getPlatformClassLoader","()Ljava/lang/ClassLoader;");if(!platform)return JNI_FALSE;
    jobject platform_loader=(*env)->CallStaticObjectMethod(env,loader_type,platform);
    if(platform_loader){transcen_platform_loader=(*env)->NewGlobalRef(env,platform_loader);(*env)->DeleteLocalRef(env,platform_loader);}
    (*env)->DeleteLocalRef(env,loader_type);if((*env)->ExceptionCheck(env))return JNI_FALSE;
    jclass lc = (*env)->FindClass(env,"transcen/reinforced/ReinforcedLayer"); if (!lc) return JNI_FALSE;
    layer = (*env)->NewGlobalRef(env,lc); jobject module = (*env)->GetModule(env,layer);
    layer_module = (*env)->NewGlobalRef(env,module); (*env)->DeleteLocalRef(env,module);
    JNINativeMethod methods[] = {
        {"nativeReleaseFlags","()I",(void *)transcen_configuration_flags},
        {"nativeFields","(Ljava/lang/Class;)[Ljava/lang/reflect/Field;",(void *)fields},
        {"nativeClasses","()[Ljava/lang/Class;",(void *)classes},
        {"nativeInstances","(Ljava/lang/Class;)[Ljava/lang/Object;",(void *)instances},
        {"nativeRead","(Ljava/lang/Object;Ljava/lang/reflect/Field;)Ljava/lang/Object;",(void *)read_field},
        {"nativeWrite","(Ljava/lang/Object;Ljava/lang/reflect/Field;Ljava/lang/Object;)V",(void *)write_field},
        {"nativeRetransform","([Ljava/lang/Class;)Z",(void *)transcen_retransform},
        {"transcenClassFailed","(Ljava/lang/Class;)Z",(void *)transcen_class_failed},
        {"transcenClassGuardAudit","(Ljava/lang/Class;[I)I",(void *)transcen_class_guarded},
        {"transcenNativeInspectClass","(Ljava/lang/Class;)[B",(void *)transcen_inspect_class},
        {"transcenRetryGuards","([Ljava/lang/Class;)Z",(void *)transcen_retry_guards},
        {"transcenDefine","(Ljava/lang/Class;[B)Z",(void *)transcen_redefine},
        {"transcenPublishReturn","(Z)V",(void *)transcen_publish_return},
        {"transcenGlobalReturn","(Ljava/lang/Class;)Z",(void *)transcen_global_return},
        {"transcenSuppressReplacement","()Z",(void *)transcen_suppress_replacement},
        {"transcenDenyImageBytes","([B)Z",(void *)reinforce2_deny_image_bytes},
#ifndef REINFORCE2_LEGACY_ABI
        {"reinforce2ResetDeniedLoad","()V",(void *)transcen_reset_denied_load},
        {"reinforce2ConsumeDeniedLoad","()Z",(void *)transcen_consume_denied_load},
        {"reinforce2ResetDeniedJvmti","()V",(void *)transcen_reset_denied_jvmti},
        {"reinforce2ConsumeDeniedJvmti","()Z",(void *)transcen_consume_denied_jvmti},
        {"reinforce2DisableNative","(Ljava/lang/Class;)I",(void *)transcen_disable_native},
        {"reinforce2HasSeizedNativeThread","()Z",(void *)transcen_has_seized_native_thread},
#endif
        {"transcenNativeBan","(Ljava/util/UUID;)V",(void *)transcen_ban},
        {"transcenNativeBanned","(Ljava/util/UUID;)Z",(void *)transcen_banned},
        {"transcenNativeVital","()F",(void *)transcen_vital}
        ,{"transcenNativeOwn","(Ljava/lang/Class;)Z",(void *)transcen_own}
        ,{"transcenNativeOwnAuthority","(Ljava/lang/Class;)Z",(void *)transcen_own_authority}

        ,{"transcenArchiveDigest","(Ljava/lang/String;)Ljava/lang/String;",(void *)reinforce2_archive_digest}
        ,{"transcenObjectSize","(Ljava/lang/Object;)J",(void *)transcen_object_size}
        ,{"transcenObjectClass","(Ljava/lang/Object;)Ljava/lang/Class;",(void *)transcen_object_class}
        ,{"transcenTraceKlassWrite","()V",(void *)transcen_trace_klass_write}
        ,{"transcenVtable","(Ljava/lang/Class;Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;)Z",(void *)transcen_vtable}
        ,{"transcenVtableSweep","()V",(void *)transcen_vtable_sweep}
        ,{"transcenNativeCapturing","()Z",(void *)transcen_capturing}
        ,{"transcenNativeRestoreRuntime","([Ljava/lang/Class;[[B)Z",(void *)transcen_restore_runtime}
        ,{"transcenNativeDeathWindow","(J)V",(void *)transcen_native_death_window}
        ,{"transcenNativeDeathOverlay","(JZ)V",(void *)transcen_native_death_overlay}
        ,{"transcenNativeDeathReleaseCursor","(J)V",(void *)transcen_native_death_release_cursor}
        ,{"transcenNativeUiAccessStart","(JLjava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z",(void *)transcen_native_uiaccess_start}
        ,{"transcenNativeUiAccessUpdate","(JII[F[IIII)I",(void *)transcen_native_uiaccess_update}
        ,{"transcenNativeUiAccessHide","()V",(void *)transcen_native_uiaccess_hide}
        ,{"transcenNativeUiAccessClose","()V",(void *)transcen_native_uiaccess_close}
        ,{"transcenNativeSealRestartWindow","()V",(void *)transcen_native_seal_restart_window}
        ,{"transcenNativeRestartJavaScope","(Z)V",(void *)transcen_native_restart_java_scope}
        ,{"transcenNativeRestartSpawn","(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;[Ljava/lang/String;[I)Z",(void *)transcen_native_restart_spawn}
        ,{"transcenNativeRestartExit","(I)V",(void *)transcen_native_restart_exit}
        ,{"transcenNativeTamperTerminate","(I)V",(void *)transcen_native_tamper_terminate}
        ,{"transcenNativeCommandLine","()[Ljava/lang/String;",(void *)transcen_native_command_line}
        ,{"transcenNativeRestartProof","()Ljava/lang/String;",(void *)transcen_native_restart_proof}
        ,{"transcenNativeVerifiedRestart","()Z",(void *)transcen_native_verified_restart}
        ,{"transcenNativePrepareAgentRestart","()[Ljava/lang/String;",(void *)transcen_native_prepare_agent_restart}
        ,{"transcenAdoptAgentBoot","(Ljava/lang/Class;)Z",(void *)transcen_adopt_agent_boot}
        ,{"transcenActivateFullProtection","()Z",(void *)transcen_activate_full_protection}
        ,{"transcenNativeWindowGuard","(JZ)V",(void *)transcen_native_window_guard}
    };
    int method_count=(int)(sizeof(methods)/sizeof(methods[0]));
    if((size_t)method_count>sizeof(transcen_bound_ids)/sizeof(transcen_bound_ids[0])){
        (*env)->DeleteLocalRef(env, lc);
        transcen_throw(env,"java/lang/IllegalStateException","Native binding protection table is too small");
        return JNI_FALSE;
    }
    if ((*env)->RegisterNatives(env,layer,methods,method_count) != JNI_OK) {
        (*env)->DeleteLocalRef(env, lc);
        return JNI_FALSE;
    }
    for(int i=0;i<method_count;i++){transcen_bound_ids[i]=(*env)->GetStaticMethodID(env,layer,methods[i].name,methods[i].signature);transcen_bound_addresses[i]=methods[i].fnPtr;if(!transcen_bound_ids[i]){(*env)->DeleteLocalRef(env, lc);return JNI_FALSE;}}
    InterlockedExchange(&transcen_bound_count,method_count);
    (*env)->DeleteLocalRef(env, lc);
    jclass origins=(*env)->FindClass(env,"transcen/reinforced/TranscenOrigins");if(!origins)return JNI_FALSE;transcen_controller=(*env)->NewGlobalRef(env,origins);transcen_control_method=(*env)->GetStaticMethodID(env,origins,"transcenControl","()Z");if(!transcen_control_method){(*env)->DeleteLocalRef(env,origins);return JNI_FALSE;}
    if(boot_self){
        const char *boot_fn=light_mode?"transcenBootLight":"transcenBoot";
        jmethodID boot_origin=(*env)->GetStaticMethodID(env,origins,boot_fn,"(Ljava/lang/Class;)V");if(!boot_origin){(*env)->DeleteLocalRef(env,origins);return JNI_FALSE;}
        (*env)->CallStaticVoidMethod(env,origins,boot_origin,boot_self);
    }
    (*env)->DeleteLocalRef(env,origins);if((*env)->ExceptionCheck(env))return JNI_FALSE;
    transcen_foreign_method=(*env)->GetStaticMethodID(env,transcen_controller,"transcenForeign","(Ljava/lang/Class;)Z");
    transcen_operation_method=(*env)->GetStaticMethodID(env,transcen_controller,"reinforce2TrustedOperation","()Z");
    if(!transcen_foreign_method||!transcen_operation_method)return JNI_FALSE;
    return JNI_TRUE;
}

static jboolean transcen_install_full_core(JNIEnv *env, jclass boot_self, int from_agent_vminit) {
    (void)from_agent_vminit;
    if (InterlockedCompareExchange(&transcen_full_installed, 1, 0) != 0) return JNI_TRUE;
    transcen_ensure_fortress_early();
    if (boot_self) {
        jclass origins = (*env)->FindClass(env, "transcen/reinforced/TranscenOrigins");
        if (!origins) return JNI_FALSE;
        jmethodID boot_origin = (*env)->GetStaticMethodID(env, origins, "transcenBoot", "(Ljava/lang/Class;)V");
        if (boot_origin) (*env)->CallStaticVoidMethod(env, origins, boot_origin, boot_self);
        (*env)->DeleteLocalRef(env, origins);
        if ((*env)->ExceptionCheck(env)) return JNI_FALSE;
    }
    transform = (*env)->GetStaticMethodID(env,layer,"transformDefined","(Ljava/lang/ClassLoader;[BLjava/lang/Class;Ljava/security/ProtectionDomain;)[B");
    transform_hidden=(*env)->GetStaticMethodID(env,layer,"transformHidden","(Ljava/lang/ClassLoader;[B)[B");
    transform_early_process=(*env)->GetStaticMethodID(env,layer,"transformEarlyProcess","([B)[B");
    transform_early_thread=(*env)->GetStaticMethodID(env,layer,"transformEarlyThread","([B)[B");
    transform_early_unsafe=(*env)->GetStaticMethodID(env,layer,"transformEarlyUnsafe","([B)[B");
    transform_early_exit=(*env)->GetStaticMethodID(env,layer,"transformEarlyExit","([B)[B");
    transform_early_instrumentation=(*env)->GetStaticMethodID(env,layer,"transformEarlyInstrumentation","([B)[B");
    transform_early_collections=(*env)->GetStaticMethodID(env,layer,"transformEarlyCollections","([B)[B");
    capture_hidden=(*env)->GetStaticMethodID(env,layer,"captureHidden","(Ljava/lang/Class;Ljava/lang/Class;[B)V");
    generated_runtime=(*env)->GetStaticMethodID(env,layer,"generatedRuntime","(Ljava/lang/Class;)Z");
    transform_deferred=(*env)->GetStaticMethodID(env,layer,"transformDeferred","(Ljava/lang/ClassLoader;[B)[B");
    prepared_deferred=(*env)->GetStaticMethodID(env,layer,"preparedDeferred","(Ljava/lang/Class;)V");
    transcen_mirror_klass=(*env)->GetStaticMethodID(env,layer,"transcenMirrorKlass","(Ljava/lang/Class;I)J");
    fallback_original_bytes=(*env)->GetStaticMethodID(env,layer,"fallbackOriginalBytes","(Ljava/lang/Class;)[B");
    jclass jl_class=(*env)->FindClass(env,"java/lang/Class");
    if(jl_class){
        class_get_pd=(*env)->GetMethodID(env,jl_class,"getProtectionDomain","()Ljava/security/ProtectionDomain;");
        (*env)->DeleteLocalRef(env,jl_class);
    }
    if(!transform||!transform_hidden||!transform_early_process||!transform_early_thread||!transform_early_unsafe||!transform_early_exit||!transform_early_instrumentation||!transform_early_collections||!capture_hidden||!generated_runtime||!transcen_mirror_klass||!transform_deferred||!prepared_deferred||!fallback_original_bytes)return JNI_FALSE;
    jmethodID warm_deferred=(*env)->GetStaticMethodID(env,layer,"warmDeferred","()V");
    if(!warm_deferred)return JNI_FALSE;
    (*env)->CallStaticVoidMethod(env,layer,warm_deferred);
    if((*env)->ExceptionCheck(env))return JNI_FALSE;

    jclass repair=(*env)->FindClass(env,"transcen/reinforced/TranscenOwnRepair");
    if(!repair)return JNI_FALSE;
    jmethodID install_baseline=(*env)->GetStaticMethodID(env,repair,"installBaseline","([B)V");
    if(!install_baseline){(*env)->DeleteLocalRef(env,repair);return JNI_FALSE;}
    unsigned char *plain_baseline=HeapAlloc(GetProcessHeap(),0,(size_t)transcen_sealed_baseline.size);
    if(!plain_baseline){transcen_throw(env,"java/lang/OutOfMemoryError","Sealed baseline allocation failed");return JNI_FALSE;}
    NTSTATUS baseline_status=transcen_unseal_authority(&transcen_sealed_baseline,plain_baseline);
    jbyteArray restored_baseline=NULL;
    if(baseline_status>=0){restored_baseline=(*env)->NewByteArray(env,transcen_sealed_baseline.size);
        if(restored_baseline)(*env)->SetByteArrayRegion(env,restored_baseline,0,transcen_sealed_baseline.size,(jbyte *)plain_baseline);}
    SecureZeroMemory(plain_baseline,(size_t)transcen_sealed_baseline.size);HeapFree(GetProcessHeap(),0,plain_baseline);
    if(baseline_status<0){fprintf(stderr,"[reinforced-layer] own repair archive authentication failed status=0x%08lx; install rejected\n",(unsigned long)baseline_status);
        transcen_throw(env,"java/lang/SecurityException","Own repair archive authentication failed");return JNI_FALSE;}
    if(!restored_baseline)return JNI_FALSE;
    (*env)->CallStaticVoidMethod(env,repair,install_baseline,restored_baseline);
    (*env)->DeleteLocalRef(env,restored_baseline);
    fprintf(stderr,"[reinforced-layer] authenticated sealed repair archive installed; native plaintext buffer erased\n");
    (*env)->DeleteLocalRef(env,repair);
    if((*env)->ExceptionCheck(env))return JNI_FALSE;

    jvmtiEventCallbacks cb; memset(&cb,0,sizeof(cb)); cb.ClassFileLoadHook = load_hook; cb.ClassPrepare = prepared;cb.NativeMethodBind=transcen_bind;
    if(transcen_api.SetEventCallbacks(ti,&cb,sizeof(cb))!=JVMTI_ERROR_NONE)return JNI_FALSE;
    if(transcen_api.SetEventNotificationMode(ti,JVMTI_ENABLE,JVMTI_EVENT_CLASS_FILE_LOAD_HOOK,NULL)!=JVMTI_ERROR_NONE)return JNI_FALSE;
    if(transcen_api.SetEventNotificationMode(ti,JVMTI_ENABLE,JVMTI_EVENT_CLASS_PREPARE,NULL)!=JVMTI_ERROR_NONE)return JNI_FALSE;
    if(transcen_api.SetEventNotificationMode(ti,JVMTI_ENABLE,JVMTI_EVENT_NATIVE_METHOD_BIND,NULL)!=JVMTI_ERROR_NONE)return JNI_FALSE;

    HMODULE java = GetModuleHandleA("java.dll");
    void *target = java ? (void *)GetProcAddress(java,"Java_java_lang_ClassLoader_defineClass0") : NULL;
    const struct jvmtiInterface_1_ *hook_api = g_fortress.vtable_valid ? &g_fortress.jvm_clean_vtable : &transcen_api;
    MH_STATUS status = MH_Initialize();
    if (status == MH_OK || status == MH_ERROR_ALREADY_INITIALIZED) {
        status = MH_CreateHook(target,(void *)define_hook,(void **)&original_define0);
        if (status == MH_OK) status = MH_EnableHook(target);
        if (status == MH_OK) fortress_watch_prologue(target);
    }
    fprintf(stderr,"[reinforced-layer] generic defineClass0 MinHook status=%d\n",status); fflush(stderr);
    if(status==MH_OK){
        status=MH_CreateHook((void *)hook_api->DisposeEnvironment,(void *)transcen_dispose_guard,(void **)&transcen_dispose_original);
        if(status==MH_OK)status=MH_EnableHook((void *)hook_api->DisposeEnvironment);
        if(status==MH_OK)fortress_watch_prologue((void *)hook_api->DisposeEnvironment);
        fprintf(stderr,"[transcen-main] Own JVMTI environment lifetime guard status=%d\n",status);
    }
    if(status==MH_OK){
        void *writer=(void *)GetProcAddress(GetModuleHandleA("kernel32.dll"),"WriteProcessMemory");
        status=MH_CreateHook(writer,(void *)transcen_write_guard,(void **)&transcen_write_original);
        if(status==MH_OK)status=MH_EnableHook(writer);
        if(status==MH_OK)fortress_watch_prologue(writer);
        fprintf(stderr,"[transcen-main] Own JVMTI environment memory guard status=%d\n",status);
    }
    if(status==MH_OK){
        status=MH_CreateHook((void *)hook_api->SetEventCallbacks,(void *)transcen_callbacks_guard,(void **)&transcen_callbacks_original);
        if(status==MH_OK)status=MH_EnableHook((void *)hook_api->SetEventCallbacks);
        if(status==MH_OK)fortress_watch_prologue((void *)hook_api->SetEventCallbacks);
        fprintf(stderr,"[transcen-main] Own JVMTI callback integrity guard status=%d\n",status);
    }
    if(status==MH_OK){
        status=MH_CreateHook((void *)hook_api->SetEventNotificationMode,(void *)transcen_mode_guard,(void **)&transcen_mode_original);
        if(status==MH_OK)status=MH_EnableHook((void *)hook_api->SetEventNotificationMode);
        if(status==MH_OK)fortress_watch_prologue((void *)hook_api->SetEventNotificationMode);
        fprintf(stderr,"[transcen-main] Own JVMTI event integrity guard status=%d\n",status);
    }
    if (status != MH_OK || !reinforce2_install(hook_api, transcen_environment_owned,transcen_native_origin)) return JNI_FALSE;
    {
        void *reg_nat = (void *)(*env)->RegisterNatives;
        if (reg_nat && !original_register_natives) {
            MH_STATUS rst = MH_CreateHook(reg_nat, (void *)transcen_register_natives_guard, (void **)&original_register_natives);
            if (rst == MH_OK) rst = MH_EnableHook(reg_nat);
            if (rst == MH_OK) {
                fortress_watch_prologue(reg_nat);
                fprintf(stderr, "[reinforce2] Foreign JNI RegisterNatives abort-containment ready\n");
            }
        }
        void *set_sobj = (void *)(*env)->SetStaticObjectField;
        if (set_sobj && !original_set_static_obj) {
            MH_STATUS sst = MH_CreateHook(set_sobj, (void *)transcen_set_static_obj_guard, (void **)&original_set_static_obj);
            if (sst == MH_OK) sst = MH_EnableHook(set_sobj);
            if (sst == MH_OK) {
                reinforce2_set_static_obj_original(original_set_static_obj);
                fortress_watch_prologue(set_sobj);
                fprintf(stderr, "[reinforce2] Untrusted native thread abort-seizure & completion drain ready\n");
            }
        }
    }
    fortress_watch_prologue((void *)hook_api->RelinquishCapabilities);
    if(boot_self){
        jmethodID install_service_policy = (*env)->GetStaticMethodID(env, layer,
                "installServiceTransformPolicy", "(Ljava/lang/Class;)V");
        if (!install_service_policy) return JNI_FALSE;
        (*env)->CallStaticVoidMethod(env, layer, install_service_policy, boot_self);
        if ((*env)->ExceptionCheck(env)) return JNI_FALSE;
    }
    jmethodID install_thread_policy = (*env)->GetStaticMethodID(env, layer, "installThreadStartPolicy", "()V");
    if (!install_thread_policy) return JNI_FALSE;
    (*env)->CallStaticVoidMethod(env, layer, install_thread_policy);
    if ((*env)->ExceptionCheck(env)) return JNI_FALSE;
    const char *fortress_stage = NULL;
    if (!fortress_install_runtime_hooks(env, transcen_transform_class_bytes, allow_runtime,
            transcen_class_loader_of, transcen_get_linkage_env_cb,
            transcen_get_pending_env_cb, transcen_is_primary_cflh_retired_cb,
            transcen_environment_owned, load_hook, transcen_linkage_hook,
            prepared, transcen_bind, reinforce2_is_trusted_native_code,
            reinforce2_patrol_rogue_threads, reinforce2_set_watchdog_tid, &fortress_stage)) {
        fprintf(stderr, "[transcen-main] JVMTI fortress initialization failed stage=%s\n",
                fortress_stage ? fortress_stage : "unknown");
        fflush(stderr);
        return JNI_FALSE;
    }
    InterlockedExchange(&transcen_ready, 1);
    return JNI_TRUE;
}
static jboolean JNICALL start(JNIEnv *env, jclass self, jstring path, jbyteArray baseline,jint flags,jbyteArray digests,jobjectArray extra_paths) {
    if(InterlockedCompareExchange(&transcen_agent_bootstrapped,0,0)!=0){
        if(InterlockedCompareExchange(&transcen_agent_service_wired,1,0)==0){
            jobject boot_loader=NULL;
            if(transcen_api.GetClassLoader(ti,self,&boot_loader)==JVMTI_ERROR_NONE&&boot_loader){
                transcen_boot_loader=(*env)->NewGlobalRef(env,boot_loader);
                (*env)->DeleteLocalRef(env,boot_loader);
            }
            jclass origins=(*env)->FindClass(env,"transcen/reinforced/TranscenOrigins");
            if(origins){
                jmethodID boot_origin=(*env)->GetStaticMethodID(env,origins,"transcenBoot","(Ljava/lang/Class;)V");
                if(boot_origin)(*env)->CallStaticVoidMethod(env,origins,boot_origin,self);
                (*env)->DeleteLocalRef(env,origins);
            }
            if((*env)->ExceptionCheck(env))return JNI_FALSE;
            jmethodID install_service_policy=(*env)->GetStaticMethodID(env,layer,"installServiceTransformPolicy","(Ljava/lang/Class;)V");
            if(install_service_policy)(*env)->CallStaticVoidMethod(env,layer,install_service_policy,self);
            if((*env)->ExceptionCheck(env))return JNI_FALSE;
            fprintf(stderr,"[reinforced-layer] Adopted highest-priority Agent_OnLoad fortress and wired ModLauncher service policy\n");
            fflush(stderr);
        }
        return InterlockedCompareExchange(&transcen_ready,0,0)?JNI_TRUE:JNI_FALSE;
    }
    if(InterlockedCompareExchange(&transcen_started,1,0)!=0)return JNI_FALSE;
    const char baseline_marker[]="sealed-native-authority-v1";
    char supplied_marker[sizeof(baseline_marker)]={0};
    if(!baseline||(*env)->GetArrayLength(env,baseline)!=(jsize)(sizeof(baseline_marker)-1)){
        transcen_throw(env,"java/lang/SecurityException","Expected sealed own baseline marker");return JNI_FALSE;
    }
    (*env)->GetByteArrayRegion(env,baseline,0,sizeof(baseline_marker)-1,(jbyte *)supplied_marker);
    if(memcmp(supplied_marker,baseline_marker,sizeof(baseline_marker)-1)){
        transcen_throw(env,"java/lang/SecurityException","Own baseline marker mismatch");return JNI_FALSE;
    }
    if(!reinforce2_configure(env,flags,digests,extra_paths))return JNI_FALSE;
    unsigned char restart_secret[32];
    for(size_t i=0;i<32;i++)restart_secret[i]=(unsigned char)((transcen_k0[i]^transcen_k1[i])^((transcen_k2[i]&~transcen_k3[i])|(~transcen_k2[i]&transcen_k3[i])));
    reinforce2_set_restart_secret(restart_secret);
    SecureZeroMemory(restart_secret,sizeof(restart_secret));
    if(!reinforce2_ensure_sha256())return JNI_FALSE;
    const char *file = (*env)->GetStringUTFChars(env,path,NULL);
    if(!file)return JNI_FALSE;
    transcen_remember_runtime_jar_utf8(file);
    jvmtiError error = transcen_api.AddToBootstrapClassLoaderSearch(ti,file); (*env)->ReleaseStringUTFChars(env,path,file);
    if (error) { fprintf(stderr,"[reinforced-layer] bootstrap jar error=%d\n",error); return JNI_FALSE; }
    if(!reinforce2_verify_restarted_child()){
        if(!transcen_bind_layer_light(env, self, 1))return JNI_FALSE;
        InterlockedExchange(&transcen_ready, 1);
        fprintf(stderr,"[reinforced-layer] lightweight parent relaunch mode ready; deferring full fortress to -agentpath child\n");
        fflush(stderr);
        return JNI_TRUE;
    }
    if(!transcen_bind_layer_light(env, self, 0))return JNI_FALSE;
    return transcen_install_full_core(env, self, 0);
}
static void JNICALL transcen_agent_vm_init(jvmtiEnv *jenv, JNIEnv *env, jthread thread) {
    (void)jenv; (void)thread;
    transcen_api.SetEventNotificationMode(ti, JVMTI_DISABLE, JVMTI_EVENT_VM_INIT, NULL);
    jclass uuid=(*env)->FindClass(env,"java/util/UUID");
    if(!uuid){fprintf(stderr,"[reinforced-layer] Agent_OnLoad VMInit UUID lookup failed\n");return;}
    transcen_uuid_most=(*env)->GetFieldID(env,uuid,"mostSigBits","J");
    transcen_uuid_least=(*env)->GetFieldID(env,uuid,"leastSigBits","J");
    (*env)->DeleteLocalRef(env,uuid);
    if(!transcen_uuid_most||!transcen_uuid_least)return;
    if(InterlockedCompareExchange(&transcen_started,1,0)!=0)return;
    if(transcen_bind_layer_light(env, NULL, 0) && transcen_install_full_core(env, NULL, 1)){
        fprintf(stderr,"[reinforced-layer] Agent_OnLoad VMInit fortress active before main()\n");
        fflush(stderr);
    }else{
        if((*env)->ExceptionCheck(env)){
            (*env)->ExceptionDescribe(env);
            (*env)->ExceptionClear(env);
        }
        InterlockedExchange(&transcen_ready, 0);
        InterlockedExchange(&transcen_started, 0);
        layer = NULL;
        transform = NULL;
        transform_hidden = NULL;
        transform_deferred = NULL;
        prepared_deferred = NULL;
        generated_runtime = NULL;
        capture_hidden = NULL;
        if(ti){
            transcen_api.SetEventNotificationMode(ti, JVMTI_DISABLE, JVMTI_EVENT_CLASS_FILE_LOAD_HOOK, NULL);
            transcen_api.SetEventNotificationMode(ti, JVMTI_DISABLE, JVMTI_EVENT_CLASS_PREPARE, NULL);
        }
        fprintf(stderr,"[reinforced-layer] Agent_OnLoad VMInit fortress initialization failed; hooks disarmed for inner fallback\n");
        fflush(stderr);
    }
}
JNIEXPORT jint JNICALL Agent_OnLoad(JavaVM *vm, char *options, void *reserved) {
    (void)reserved;
    if(!vm||!options||strncmp(options,"shm:",4)!=0)return JNI_ERR;
    if(InterlockedCompareExchange(&transcen_loaded,1,0)!=0)return JNI_ERR;
    const char *shm_utf8=options+4;
    wchar_t shm_name[256];
    int wlen=MultiByteToWideChar(CP_UTF8,0,shm_utf8,-1,shm_name,ARRAYSIZE(shm_name));
    if(wlen<=1)goto fail;
    HANDLE mapping=OpenFileMappingW(FILE_MAP_READ,FALSE,shm_name);
    if(!mapping)goto fail;
    const unsigned char *view=(const unsigned char *)MapViewOfFile(mapping,FILE_MAP_READ,0,0,0);
    if(!view){CloseHandle(mapping);goto fail;}
    transcen_shm_header hdr;
    memcpy(&hdr,view,sizeof(hdr));
    if(hdr.magic!=TRANSCEN_SHM_MAGIC||hdr.version!=TRANSCEN_SHM_VERSION
            ||hdr.total_size<sizeof(hdr)||hdr.total_size>4*1024*1024
            ||hdr.runtime_jar_chars==0||hdr.runtime_jar_chars>32760
            ||hdr.digest_count>1024||hdr.path_count>512){
        UnmapViewOfFile(view);CloseHandle(mapping);goto fail;
    }
    const unsigned char *cursor=view+sizeof(hdr);
    const unsigned char *end=view+hdr.total_size;
    size_t jar_bytes=(size_t)(hdr.runtime_jar_chars+1)*sizeof(wchar_t);
    if((size_t)(end-cursor)<jar_bytes){UnmapViewOfFile(view);CloseHandle(mapping);goto fail;}
    wchar_t *jar_w=HeapAlloc(GetProcessHeap(),0,jar_bytes);
    if(!jar_w){UnmapViewOfFile(view);CloseHandle(mapping);goto fail;}
    memcpy(jar_w,cursor,jar_bytes);jar_w[hdr.runtime_jar_chars]=L'\0';cursor+=jar_bytes;
    size_t digests_bytes=(size_t)hdr.digest_count*32;
    if((size_t)(end-cursor)<digests_bytes){HeapFree(GetProcessHeap(),0,jar_w);UnmapViewOfFile(view);CloseHandle(mapping);goto fail;}
    const unsigned char *digests_ptr=digests_bytes?cursor:NULL;cursor+=digests_bytes;
    wchar_t **paths_arr=hdr.path_count?HeapAlloc(GetProcessHeap(),HEAP_ZERO_MEMORY,(size_t)hdr.path_count*sizeof(wchar_t *)):NULL;
    size_t parsed_paths=0;
    for(uint32_t i=0;i<hdr.path_count;i++){
        if((size_t)(end-cursor)<sizeof(uint32_t))break;
        uint32_t plen=0;memcpy(&plen,cursor,sizeof(plen));cursor+=sizeof(plen);
        size_t pbytes=(size_t)(plen+1)*sizeof(wchar_t);
        if(plen>4096||(size_t)(end-cursor)<pbytes)break;
        if(paths_arr){
            wchar_t *p=HeapAlloc(GetProcessHeap(),0,pbytes);
            if(p){memcpy(p,cursor,pbytes);p[plen]=L'\0';paths_arr[parsed_paths++]=p;}
        }
        cursor+=pbytes;
    }
    int cfg_ok=reinforce2_configure_raw(hdr.flags,digests_ptr,hdr.digest_count,(const wchar_t *const *)paths_arr,parsed_paths);
    if(paths_arr){for(size_t i=0;i<parsed_paths;i++)HeapFree(GetProcessHeap(),0,paths_arr[i]);HeapFree(GetProcessHeap(),0,paths_arr);}
    UnmapViewOfFile(view);
    CloseHandle(mapping);
    if(!cfg_ok){HeapFree(GetProcessHeap(),0,jar_w);goto fail;}

    int u8len=WideCharToMultiByte(CP_UTF8,0,jar_w,-1,NULL,0,NULL,NULL);
    char *jar_utf8=u8len>1?HeapAlloc(GetProcessHeap(),0,(size_t)u8len):NULL;
    if(!jar_utf8||WideCharToMultiByte(CP_UTF8,0,jar_w,-1,jar_utf8,u8len,NULL,NULL)<=0){
        if(jar_utf8)HeapFree(GetProcessHeap(),0,jar_utf8);
        HeapFree(GetProcessHeap(),0,jar_w);
        goto fail;
    }
    transcen_runtime_jar_w=jar_w;

    transcen_vm=vm;
    transcen_get_env=(*vm)->GetEnv;
    if(transcen_get_env(vm,(void **)&ti,JVMTI_VERSION_1_2)!=JNI_OK){HeapFree(GetProcessHeap(),0,jar_utf8);goto fail;}
    memcpy(&transcen_api,*ti,sizeof(transcen_api));
    jvmtiCapabilities caps; memset(&caps,0,sizeof(caps));
    caps.can_tag_objects=1;caps.can_generate_all_class_hook_events=1;caps.can_retransform_classes=1;
    caps.can_generate_native_method_bind_events=1;caps.can_get_bytecodes=1;caps.can_get_constant_pool=1;caps.can_redefine_classes=1;
    if(transcen_api.AddCapabilities(ti,&caps)){HeapFree(GetProcessHeap(),0,jar_utf8);goto fail;}
    transcen_saved_caps=caps;
    if(fortress_early_init(vm,ti,&caps)&&g_fortress.vtable_valid){
        memcpy(&transcen_api,&g_fortress.private_vtable,sizeof(transcen_api));
        transcen_get_env=transcen_get_env_trusted;
    }
    InterlockedExchange(&transcen_fortress_early_done,1);
    memcpy(transcen_retransform_entry,(void *)transcen_api.RetransformClasses,sizeof(transcen_retransform_entry));
    if(!transcen_hash_self_module()){HeapFree(GetProcessHeap(),0,jar_utf8);goto fail;}
    LARGE_INTEGER nonce;QueryPerformanceCounter(&nonce);
    transcen_salt=(uint64_t)nonce.QuadPart^((uint64_t)GetCurrentProcessId()<<32);
    unsigned char restart_secret[32];
    for(size_t i=0;i<32;i++)restart_secret[i]=(unsigned char)((transcen_k0[i]^transcen_k1[i])^((transcen_k2[i]&~transcen_k3[i])|(~transcen_k2[i]&transcen_k3[i])));
    reinforce2_set_restart_secret(restart_secret);
    SecureZeroMemory(restart_secret,sizeof(restart_secret));
    if(tls==TLS_OUT_OF_INDEXES)tls=TlsAlloc();
    if(transcen_retransform_tls==TLS_OUT_OF_INDEXES)transcen_retransform_tls=TlsAlloc();
    if(tls==TLS_OUT_OF_INDEXES||transcen_retransform_tls==TLS_OUT_OF_INDEXES){HeapFree(GetProcessHeap(),0,jar_utf8);goto fail;}
    jvmtiError add_err=transcen_api.AddToBootstrapClassLoaderSearch(ti,jar_utf8);
    HeapFree(GetProcessHeap(),0,jar_utf8);
    if(add_err!=JVMTI_ERROR_NONE)goto fail;
    jvmtiEventCallbacks cb; memset(&cb,0,sizeof(cb));
    cb.VMInit=transcen_agent_vm_init;
    if(transcen_api.SetEventCallbacks(ti,&cb,sizeof(cb))!=JVMTI_ERROR_NONE)goto fail;
    if(transcen_api.SetEventNotificationMode(ti,JVMTI_ENABLE,JVMTI_EVENT_VM_INIT,NULL)!=JVMTI_ERROR_NONE)goto fail;
    InterlockedExchange(&transcen_agent_bootstrapped,1);
    InterlockedExchange(&transcen_loaded,2);
    fprintf(stderr,"[reinforced-layer] Agent_OnLoad highest-priority JVMTI bootstrap armed from in-memory shm\n");
    fflush(stderr);
    return JNI_OK;
fail:
    InterlockedExchange(&transcen_loaded,0);
    return JNI_ERR;
}
JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)reserved; JNIEnv *env = NULL;
    if (InterlockedCompareExchange(&transcen_loaded, 0, 0) == 2) {
        if (!transcen_get_env || transcen_get_env(vm, (void **)&env, JNI_VERSION_1_8) != JNI_OK || !env) return JNI_ERR;
        jclass boot = transcen_find_boot_class(env);
        JNINativeMethod boot_methods[2] = {
            {TRANSCEN_BOOT_START,"(Ljava/lang/String;[BI[B[Ljava/lang/String;)Z",(void *)start},
            {TRANSCEN_BOOT_HANDSHAKE,"([B)[B",(void *)transcen_boot_handshake}
        };
        if (!boot || (*env)->RegisterNatives(env, boot, boot_methods, 2) != JNI_OK) {
            if (boot) (*env)->DeleteLocalRef(env, boot);
            return JNI_ERR;
        }
        (*env)->DeleteLocalRef(env, boot);
        return JNI_VERSION_1_8;
    }
    if (InterlockedCompareExchange(&transcen_loaded, 1, 0) != 0) return JNI_ERR;
    transcen_vm=vm;
    jvmtiCapabilities caps; memset(&caps,0,sizeof(caps)); caps.can_tag_objects = 1; caps.can_generate_all_class_hook_events = 1;caps.can_retransform_classes=1;caps.can_generate_native_method_bind_events=1;
    caps.can_get_bytecodes=1;caps.can_get_constant_pool=1;caps.can_redefine_classes=1;
    if (fortress_acquire_jvmti_resilient(vm, &env, &ti, &transcen_api, &caps)) {
        transcen_get_env = g_fortress.clean_get_env ? g_fortress.clean_get_env : (*vm)->GetEnv;
    } else {
        transcen_get_env=(*vm)->GetEnv;
        if (transcen_get_env(vm,(void **)&env,JNI_VERSION_1_8) != JNI_OK) goto fail;
        if (transcen_get_env(vm,(void **)&ti,JVMTI_VERSION_1_2) != JNI_OK) goto fail;
        memcpy(&transcen_api,*ti,sizeof(transcen_api));
        if (transcen_api.AddCapabilities(ti,&caps)) goto fail;
    }
    transcen_saved_caps=caps;
    memcpy(transcen_retransform_entry,(void *)transcen_api.RetransformClasses,sizeof(transcen_retransform_entry));
    if (!transcen_hash_self_module()) goto fail;
    LARGE_INTEGER nonce;QueryPerformanceCounter(&nonce);transcen_salt=(uint64_t)nonce.QuadPart^((uint64_t)GetCurrentProcessId()<<32);
    jclass uuid=(*env)->FindClass(env,"java/util/UUID");if(!uuid)goto fail;transcen_uuid_most=(*env)->GetFieldID(env,uuid,"mostSigBits","J");transcen_uuid_least=(*env)->GetFieldID(env,uuid,"leastSigBits","J");(*env)->DeleteLocalRef(env,uuid);if(!transcen_uuid_most||!transcen_uuid_least)goto fail;
    if(tls==TLS_OUT_OF_INDEXES)tls = TlsAlloc();
    if(transcen_retransform_tls==TLS_OUT_OF_INDEXES)transcen_retransform_tls=TlsAlloc();
    if(tls==TLS_OUT_OF_INDEXES||transcen_retransform_tls==TLS_OUT_OF_INDEXES)goto fail;
    jclass boot = transcen_find_boot_class(env);
    JNINativeMethod boot_methods[2] = {
        {TRANSCEN_BOOT_START,"(Ljava/lang/String;[BI[B[Ljava/lang/String;)Z",(void *)start},
        {TRANSCEN_BOOT_HANDSHAKE,"([B)[B",(void *)transcen_boot_handshake}
    };
    if (!boot || (*env)->RegisterNatives(env,boot,boot_methods,2) != JNI_OK) {
        if (boot) (*env)->DeleteLocalRef(env,boot);
        goto fail;
    }
    (*env)->DeleteLocalRef(env,boot);
    jclass launcher = (*env)->FindClass(env, TRANSCEN_LAUNCHER_CLASS);
    if (launcher) {
        JNINativeMethod launcher_method = {
            TRANSCEN_LAUNCHER_PREPARE,
            "(Ljava/lang/String;I[B[Ljava/lang/String;)[Ljava/lang/String;",
            (void *)transcen_jar_prepare_launch
        };
        (*env)->RegisterNatives(env, launcher, &launcher_method, 1);
        (*env)->DeleteLocalRef(env, launcher);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    } else if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
    }
    InterlockedExchange(&transcen_loaded, 2);
    return JNI_VERSION_1_8;
fail:
    InterlockedExchange(&transcen_loaded, 0);
    return JNI_ERR;
}

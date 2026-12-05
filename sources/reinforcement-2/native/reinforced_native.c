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

static jvmtiEnv *ti;
static struct jvmtiInterface_1_ transcen_api;
static unsigned char transcen_retransform_entry[16];
static JavaVM *transcen_vm;
static jvmtiEnv *volatile transcen_pending_ti;
static jvmtiEnv *transcen_linkage_ti;
static jvmtiError (JNICALL *transcen_dispose_original)(jvmtiEnv *);
static jvmtiError (JNICALL *transcen_callbacks_original)(jvmtiEnv *,const jvmtiEventCallbacks *,jint);
static jvmtiError (JNICALL *transcen_mode_original)(jvmtiEnv *,jvmtiEventMode,jvmtiEvent,jthread,...);
static volatile LONG transcen_callbacks_reported,transcen_mode_reported;
static volatile LONG transcen_disposal_reported;
static jvmtiError JNICALL transcen_dispose_guard(jvmtiEnv *candidate){
    if(candidate==ti||candidate==transcen_linkage_ti||candidate==transcen_pending_ti){
        if(InterlockedCompareExchange(&transcen_disposal_reported,1,0)==0)
            fprintf(stderr,"[transcen-main] Foreign disposal of own JVMTI environment blocked\n");
        return JVMTI_ERROR_ACCESS_DENIED;
    }
    return transcen_dispose_original(candidate);
}
static jint (JNICALL *transcen_get_env)(JavaVM *,void **,jint);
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
static jmethodID transform, transform_hidden, transform_early_process, transform_early_thread, transform_early_unsafe;
static jmethodID transform_deferred,prepared_deferred;
static jmethodID capture_hidden,generated_runtime;
static jmethodID transcen_mirror_klass;
static DWORD tls;
static DWORD transcen_retransform_tls;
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
static jmethodID transcen_bound_ids[32];
static void *transcen_bound_addresses[32];
static volatile LONG transcen_bound_count;
#include "transcen_vtable.h"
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
static jboolean JNICALL transcen_capturing(JNIEnv *env,jclass self){
    (void)env;(void)self;
    return (ULONG_PTR)TlsGetValue(tls)==transcen_capture_context?JNI_TRUE:JNI_FALSE;
}
static void JNICALL transcen_bind(jvmtiEnv *j,JNIEnv *env,jthread thread,jmethodID method,void *address,void **replacement){
    (void)j;(void)env;(void)thread;(void)address;LONG count=transcen_bound_count;for(LONG i=0;i<count;i++)if(method==transcen_bound_ids[i]){*replacement=transcen_bound_addresses[i];return;}
}
static int transcen_restore(jvmtiEnv *j,const char *name,jint *size,unsigned char **bytes){
    for(size_t i=0;i<sizeof(transcen_authority)/sizeof(transcen_authority[0]);i++)if(!strcmp(name,transcen_authority[i].name)){
        unsigned char *out=NULL;if(transcen_api.Allocate(j,transcen_authority[i].size,&out)!=JVMTI_ERROR_NONE)return 0;
        memcpy(out,transcen_authority[i].bytes,(size_t)transcen_authority[i].size);*size=transcen_authority[i].size;*bytes=out;return 1;
    }return 0;
}

static jboolean JNICALL transcen_own(JNIEnv *env,jclass self,jclass type){
    (void)self;jobject loader=NULL;char *signature=NULL;int own=0;
    if(transcen_api.GetClassLoader(ti,type,&loader)!=JVMTI_ERROR_NONE)return JNI_FALSE;
    if(loader){(*env)->DeleteLocalRef(env,loader);return JNI_FALSE;}
    if(transcen_api.GetClassSignature(ti,type,&signature,NULL)==JVMTI_ERROR_NONE&&signature){
        size_t length=strlen(signature);if(length>2){signature[length-1]=0;for(size_t i=0;i<sizeof(transcen_authority)/sizeof(transcen_authority[0]);i++)if(!strcmp(signature+1,transcen_authority[i].name)){own=1;break;}}
        transcen_api.Deallocate(ti,(unsigned char *)signature);
    }return own?JNI_TRUE:JNI_FALSE;
}
static void allow_runtime(JNIEnv *env, jclass type) {
    if (!type || !layer_module) return;
    jobject module = (*env)->GetModule(env, type);
    if (module) { transcen_api.AddModuleReads(ti, module, layer_module); (*env)->DeleteLocalRef(env, module); }
}
static jbyteArray patch(JNIEnv *env, jobject loader, jbyteArray input,jclass redef,int hidden,int early_bootstrap,jobject domain) {
    if (TlsGetValue(tls)) return NULL;
    TlsSetValue(tls, (void *)1);
    jbyteArray output = early_bootstrap ? (*env)->CallStaticObjectMethod(env,layer,
            early_bootstrap==1?transform_early_process:early_bootstrap==2?transform_early_thread:transform_early_unsafe,input)
        : hidden ? (*env)->CallStaticObjectMethod(env,layer,transform_hidden,loader,input)
                 : (*env)->CallStaticObjectMethod(env,layer,transform,loader,input,redef,domain);
    TlsSetValue(tls, NULL);
    return (*env)->ExceptionCheck(env) ? NULL : output;
}
static void JNICALL load_hook(jvmtiEnv *j, JNIEnv *env, jclass redef, jobject loader,
        const char *name, jobject pd, jint size, const unsigned char *bytes,
        jint *new_size, unsigned char **new_bytes) {
    if (j == ti) reinforce2_audit_render_class(name, size, bytes,
            redef ? "redefine-input" : "define-input");
    else if (j == transcen_linkage_ti) reinforce2_audit_render_class(name, size, bytes,
            redef ? "linkage-redefine-input" : "linkage-define-input");
    if(j!=transcen_linkage_ti&&j!=transcen_pending_ti)transcen_record_callback(j,env,redef);

    int early_bootstrap = 0;
    if(!loader && redef && name){
        if(!strcmp(name,"java/lang/ProcessBuilder"))early_bootstrap=1;
        if(!strcmp(name,"java/lang/Thread"))early_bootstrap=2;
        if(!strcmp(name,"sun/misc/Unsafe")||!strcmp(name,"jdk/internal/misc/Unsafe"))early_bootstrap=3;
    }
    unsigned char *restored_image=NULL;
    if(name&&(!loader||(transcen_boot_loader&&(*env)->IsSameObject(env,loader,transcen_boot_loader)))
            &&transcen_restore(j,name,new_size,new_bytes)){
        if(early_bootstrap!=3)return;
        restored_image=*new_bytes;
        bytes=restored_image;
        size=*new_size;
        *new_bytes=NULL;
        *new_size=0;
    }
    if(!early_bootstrap&&(!loader||(transcen_platform_loader&&(*env)->IsSameObject(env,loader,transcen_platform_loader))))return;
    void *context=TlsGetValue(tls);
    if(context&&(transcen_boot_loader&&(*env)->IsSameObject(env,loader,transcen_boot_loader)))return;
    if(context==(void *)3){
        transcen_throw(env,"java/lang/IllegalStateException","Recursive minimal class guard was not preloaded");
        if(restored_image)transcen_api.Deallocate(j,restored_image);
        return;
    }
    jbyteArray input = (*env)->NewByteArray(env, size);
    if (!input) {if(restored_image)transcen_api.Deallocate(j,restored_image);return;}
    (*env)->SetByteArrayRegion(env, input, 0, size, (const jbyte *)bytes);
    if(restored_image)transcen_api.Deallocate(j,restored_image);
    jbyteArray output;
    if(context){
        TlsSetValue(tls,(void *)3);
        output=(*env)->CallStaticObjectMethod(env,layer,transform_deferred,loader,input);
        if(redef&&output&&!(*env)->ExceptionCheck(env))(*env)->CallStaticVoidMethod(env,layer,prepared_deferred,redef);
        TlsSetValue(tls,context);
    }else output=patch(env, loader, input,redef,0,early_bootstrap,pd);
    if (output) {
        jsize length = (*env)->GetArrayLength(env, output); unsigned char *buffer = NULL;
        if (transcen_api.Allocate(j, length, &buffer) == JVMTI_ERROR_NONE) {
            (*env)->GetByteArrayRegion(env, output, 0, length, (jbyte *)buffer);
            *new_size = length; *new_bytes = buffer;
            if (j == ti) reinforce2_audit_render_class(name, length, buffer,
                    redef ? "redefine-output" : "define-output");
        }
        (*env)->DeleteLocalRef(env, output);
    }
    (*env)->DeleteLocalRef(env, input);
}
static void JNICALL prepared(jvmtiEnv *j, JNIEnv *env, jthread thread, jclass type) {
    (void)j; (void)thread; allow_runtime(env, type);
    if(prepared_deferred&&!(*env)->ExceptionCheck(env))(*env)->CallStaticVoidMethod(env,layer,prepared_deferred,type);
}
static jclass JNICALL define_hook(JNIEnv *env, jclass self, jobject loader, jclass lookup,
        jstring name, jbyteArray bytes, jint off, jint length, jobject pd,
        jboolean init, jint flags, jobject data) {
    jbyteArray input = NULL, output = NULL;

    if(!(flags&2))return original_define0(env,self,loader,lookup,name,bytes,off,length,pd,init,flags,data);
    void *definition_context=TlsGetValue(tls);
    if(definition_context){

        jclass result=original_define0(env,self,loader,lookup,name,bytes,off,length,pd,init,flags,data);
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
    if(generated)return original_define0(env,self,loader,lookup,name,bytes,off,length,pd,init,flags,data);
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
    jclass result = original_define0(env, self, loader, lookup, name, output ? output : bytes,
            output ? 0 : off, output ? (*env)->GetArrayLength(env, output) : length, pd, init, flags, data);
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
    jclass fc = (*env)->FindClass(env, "java/lang/reflect/Field");
    if (transcen_api.GetClassFields(ti, type, &count, &ids) != JVMTI_ERROR_NONE) count = 0;
    jobjectArray result = (*env)->NewObjectArray(env, count, fc, NULL);
    for (int i = 0; i < count; i++) {
        jint mods = 0; transcen_api.GetFieldModifiers(ti, type, ids[i], &mods);
        jobject f = (*env)->ToReflectedField(env, type, ids[i], (mods & 8) ? JNI_TRUE : JNI_FALSE);
        if (f) { (*env)->SetObjectArrayElement(env, result, i, f); (*env)->DeleteLocalRef(env, f); }
    }
    if (ids) transcen_api.Deallocate(ti, (unsigned char *)ids);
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
    transcen_api.GetFieldModifiers(ti, type, id, &mods); *stat = (mods & 8) != 0;
    transcen_api.GetFieldName(ti, type, id, NULL, &sig, NULL);
    char result = sig ? sig[0] : 0;
    if (sig) transcen_api.Deallocate(ti, (unsigned char *)sig);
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
    if (transcen_api.GetLoadedClasses(ti,&count,&loaded) != JVMTI_ERROR_NONE) return NULL;
    jclass cc = (*env)->FindClass(env,"java/lang/Class");
    jobjectArray result = (*env)->NewObjectArray(env,count,cc,NULL);
    for (int i = 0; i < count; i++) { (*env)->SetObjectArrayElement(env,result,i,loaded[i]); (*env)->DeleteLocalRef(env,loaded[i]); }
    transcen_api.Deallocate(ti,(unsigned char *)loaded); (*env)->DeleteLocalRef(env,cc); return result;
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
    fprintf(stderr,"[transcen-main] Bootstrap linkage restored classes=%d\n",TRANSCEN_LINKAGE_TYPES);
    fflush(stderr);
    return JNI_TRUE;
failed:
    transcen_api.SetEventNotificationMode(ti,JVMTI_ENABLE,JVMTI_EVENT_CLASS_FILE_LOAD_HOOK,NULL);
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
    if(!fresh_only&&!error&&request.callbacks!=count&&active==transcen_linkage_ti){
        jvmtiEventCallbacks callbacks={0};
        callbacks.ClassFileLoadHook=transcen_linkage_hook;
        callbacks.ClassPrepare=prepared;
        callbacks.NativeMethodBind=transcen_bind;
        jvmtiError repair=transcen_api.SetEventCallbacks(active,&callbacks,sizeof(callbacks));
        if(!repair)repair=transcen_api.SetEventNotificationMode(active,JVMTI_ENABLE,JVMTI_EVENT_CLASS_FILE_LOAD_HOOK,NULL);
        if(!repair){
            fprintf(stderr,"[transcen-main] Re-armed own class callback before verified retry\n");
            error=transcen_api.RetransformClasses(active,count,batch);
        }else error=repair;
    }
    if(!error&&request.callbacks!=count){
        jvmtiEnv *fresh=NULL;
        jint fresh_status=transcen_get_env(transcen_vm,(void **)&fresh,JVMTI_VERSION_1_2);
        if(fresh_status==JNI_OK&&fresh){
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
                transcen_linkage_ti=fresh;
                if(previous&&previous!=fresh){
                    transcen_mode_original(previous,JVMTI_DISABLE,JVMTI_EVENT_CLASS_FILE_LOAD_HOOK,NULL);
                    transcen_dispose_original(previous);
                }
                active=fresh;
                fprintf(stderr,"[transcen-main] Verified replacement environment retained for future class definitions\n");
            }else transcen_dispose_original(fresh);
            transcen_pending_ti=NULL;
            error=fresh_error;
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
        jvmtiError phase_error=transcen_api.GetPhase(active,&phase);
        jvmtiError capabilities_error=transcen_api.GetCapabilities(active,&capabilities);
        fprintf(stderr,"[transcen-main] Callback audit phaseError=%d phase=%d capabilitiesError=%d retransform=%d entryChanged=%d environment=%p table=%p\n",
                phase_error,phase,capabilities_error,capabilities.can_retransform_classes,
                memcmp(transcen_retransform_entry,(void *)transcen_api.RetransformClasses,sizeof(transcen_retransform_entry))!=0,
                (void *)active,(void *)*active);

        error=JVMTI_ERROR_INTERNAL;
    }
    if(error){
        char *reason=NULL;
        transcen_api.GetErrorName(ti,error,&reason);
        fprintf(stderr,"[transcen-main] retransformation error=%d reason=%s count=%d\n",error,reason?reason:"unknown",count);
        if(reason)transcen_api.Deallocate(ti,(unsigned char *)reason);
        for(jsize i=0;i<count;i++){
            char *signature=NULL;
            if(transcen_api.GetClassSignature(ti,batch[i],&signature,NULL)==JVMTI_ERROR_NONE){
                fprintf(stderr,"[transcen-main] failed batch member=%s\n",signature);
                transcen_api.Deallocate(ti,(unsigned char *)signature);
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
    jvmtiError error=transcen_api.GetClassStatus(ti,type,&status);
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
    jvmtiClassDefinition definition={type,length,(const unsigned char *)bytes};
    jvmtiError error=transcen_api.RedefineClasses(ti,1,&definition);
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
    jmethodID *methods=NULL;
    unsigned char *pool=NULL;
    jint *offsets=NULL;
    unsigned char *guards=NULL;
    jint result=-2;
    jvmtiError error=JVMTI_ERROR_NONE;
    const char *stage="GetClassMethods";
    jint at=0,index=0,tag=-1;
    jint guard_references=0;
    if((error=transcen_api.GetClassMethods(ti,type,&method_count,&methods)))goto done;
    if(!method_count){result=1;goto done;}
    stage="GetConstantPool";
    if((error=transcen_api.GetConstantPool(ti,type,&constant_count,&pool_size,&pool)))goto done;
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
        if((error=transcen_api.GetMethodModifiers(ti,methods[i],&modifiers)))goto done;
        if(modifiers&(0x0100|0x0400))continue;
        stage="GetMethodName";
        if((error=transcen_api.GetMethodName(ti,methods[i],&name,NULL,NULL)))goto done;
        int constructor=name&&name[0]=='<';
        if(name)transcen_api.Deallocate(ti,(unsigned char *)name);
        if(constructor)continue;
        stage="GetBytecodes";
        if((error=transcen_api.GetBytecodes(ti,methods[i],&length,&code)))goto done;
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
            transcen_api.GetClassSignature(ti,type,&signature,NULL);
            fprintf(stderr,"[transcen-main] Installed method guard missing class=%s methodIndex=%d\n",signature?signature:"?",i);
            if(signature)transcen_api.Deallocate(ti,(unsigned char *)signature);
            transcen_api.Deallocate(ti,code);
            result=-5;
            goto done;
        }
        transcen_api.Deallocate(ti,code);
    }
    result=1;
done:
    if(error||((result!=1)&&!strcmp(stage,"parse constant pool"))){
        char *signature=NULL;
        jint class_status=0;
        transcen_api.GetClassSignature(ti,type,&signature,NULL);
        transcen_api.GetClassStatus(ti,type,&class_status);
        fprintf(stderr,"[transcen-main] Guard audit metadata failure class=%s stage=%s status=0x%x error=%d cp=%d bytes=%d slot=%d offset=%d tag=%d\n",
                signature?signature:"?",stage,(unsigned int)class_status,error,constant_count,pool_size,index,at,tag);
        fflush(stderr);
        if(signature)transcen_api.Deallocate(ti,(unsigned char *)signature);
    }
    free(offsets);free(guards);
    if(pool)transcen_api.Deallocate(ti,pool);
    if(methods)transcen_api.Deallocate(ti,(unsigned char *)methods);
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
    if (transcen_api.GetLoadedClasses(ti,&count,&loaded) != JVMTI_ERROR_NONE) return NULL;
    for (int i = 0; i < count; i++) if ((*env)->IsAssignableFrom(env,loaded[i],entity)) transcen_api.SetTag(ti,loaded[i],TRANSCEN_HEAP_TYPE_TAG);
    jvmtiHeapCallbacks cb; memset(&cb,0,sizeof(cb)); cb.heap_iteration_callback = tag_object;
    jvmtiError error = transcen_api.IterateThroughHeap(ti,0,NULL,&cb,NULL);
    for (int i = 0; i < count; i++) { transcen_api.SetTag(ti,loaded[i],0); (*env)->DeleteLocalRef(env,loaded[i]); }
    transcen_api.Deallocate(ti,(unsigned char *)loaded);
    jlong tag = TRANSCEN_HEAP_INSTANCE_TAG; jint objects_count = 0; jobject *objects = NULL;
    transcen_api.GetObjectsWithTags(ti,1,&tag,&objects_count,&objects,NULL);
    jclass oc = (*env)->FindClass(env,"java/lang/Object");
    jobjectArray result = (*env)->NewObjectArray(env,objects_count,oc,NULL);
    for (int i = 0; i < objects_count; i++) {
        (*env)->SetObjectArrayElement(env,result,i,objects[i]); transcen_api.SetTag(ti,objects[i],0); (*env)->DeleteLocalRef(env,objects[i]);
    }
    if (objects) transcen_api.Deallocate(ti,(unsigned char *)objects);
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
static jint JNICALL transcen_disable_native(JNIEnv *env, jclass self, jclass target) {
    (void)self;
    if(!transcen_permit(env)||!target)return -1;
    return reinforce2_disable_native(env,ti,&transcen_api,target);
}
#endif
static jboolean JNICALL start(JNIEnv *env, jclass self, jstring path, jbyteArray baseline) {
    if(InterlockedCompareExchange(&transcen_started,1,0)!=0)return JNI_FALSE;
    jobject boot_loader=NULL;if(transcen_api.GetClassLoader(ti,self,&boot_loader)==JVMTI_ERROR_NONE&&boot_loader){transcen_boot_loader=(*env)->NewGlobalRef(env,boot_loader);(*env)->DeleteLocalRef(env,boot_loader);}
    jclass loader_type=(*env)->FindClass(env,"java/lang/ClassLoader");if(!loader_type)return JNI_FALSE;
    jmethodID platform=(*env)->GetStaticMethodID(env,loader_type,"getPlatformClassLoader","()Ljava/lang/ClassLoader;");if(!platform)return JNI_FALSE;
    jobject platform_loader=(*env)->CallStaticObjectMethod(env,loader_type,platform);
    if(platform_loader){transcen_platform_loader=(*env)->NewGlobalRef(env,platform_loader);(*env)->DeleteLocalRef(env,platform_loader);}
    (*env)->DeleteLocalRef(env,loader_type);if((*env)->ExceptionCheck(env))return JNI_FALSE;
    (void)self; const char *file = (*env)->GetStringUTFChars(env,path,NULL);
    jvmtiError error = transcen_api.AddToBootstrapClassLoaderSearch(ti,file); (*env)->ReleaseStringUTFChars(env,path,file);
    if (error) { fprintf(stderr,"[reinforced-layer] bootstrap jar error=%d\n",error); return JNI_FALSE; }
    jclass lc = (*env)->FindClass(env,"transcen/reinforced/ReinforcedLayer"); if (!lc) return JNI_FALSE;
    layer = (*env)->NewGlobalRef(env,lc); jobject module = (*env)->GetModule(env,layer);
    layer_module = (*env)->NewGlobalRef(env,module); (*env)->DeleteLocalRef(env,module);
    JNINativeMethod methods[] = {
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
        {"reinforce2DisableNative","(Ljava/lang/Class;)I",(void *)transcen_disable_native},
#endif
        {"transcenNativeBan","(Ljava/util/UUID;)V",(void *)transcen_ban},
        {"transcenNativeBanned","(Ljava/util/UUID;)Z",(void *)transcen_banned},
        {"transcenNativeVital","()F",(void *)transcen_vital}
        ,{"transcenNativeOwn","(Ljava/lang/Class;)Z",(void *)transcen_own}

        ,{"transcenArchiveDigest","(Ljava/lang/String;)Ljava/lang/String;",(void *)reinforce2_archive_digest}
        ,{"transcenObjectSize","(Ljava/lang/Object;)J",(void *)transcen_object_size}
        ,{"transcenVtable","(Ljava/lang/Class;Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;)Z",(void *)transcen_vtable}
        ,{"transcenVtableSweep","()V",(void *)transcen_vtable_sweep}
        ,{"transcenNativeCapturing","()Z",(void *)transcen_capturing}
        ,{"transcenNativeRestoreRuntime","([Ljava/lang/Class;[[B)Z",(void *)transcen_restore_runtime}
    };
    int method_count=(int)(sizeof(methods)/sizeof(methods[0]));
    if((size_t)method_count>sizeof(transcen_bound_ids)/sizeof(transcen_bound_ids[0])){
        transcen_throw(env,"java/lang/IllegalStateException","Native binding protection table is too small");
        return JNI_FALSE;
    }
    if ((*env)->RegisterNatives(env,layer,methods,method_count) != JNI_OK) return JNI_FALSE;
    for(int i=0;i<method_count;i++){transcen_bound_ids[i]=(*env)->GetStaticMethodID(env,layer,methods[i].name,methods[i].signature);transcen_bound_addresses[i]=methods[i].fnPtr;if(!transcen_bound_ids[i])return JNI_FALSE;}InterlockedExchange(&transcen_bound_count,method_count);
    jclass origins=(*env)->FindClass(env,"transcen/reinforced/TranscenOrigins");if(!origins)return JNI_FALSE;transcen_controller=(*env)->NewGlobalRef(env,origins);transcen_control_method=(*env)->GetStaticMethodID(env,origins,"transcenControl","()Z");if(!transcen_control_method)return JNI_FALSE;jmethodID boot_origin=(*env)->GetStaticMethodID(env,origins,"transcenBoot","(Ljava/lang/Class;)V");if(!boot_origin)return JNI_FALSE;(*env)->CallStaticVoidMethod(env,origins,boot_origin,self);(*env)->DeleteLocalRef(env,origins);if((*env)->ExceptionCheck(env))return JNI_FALSE;
    transcen_foreign_method=(*env)->GetStaticMethodID(env,transcen_controller,"transcenForeign","(Ljava/lang/Class;)Z");
    transcen_operation_method=(*env)->GetStaticMethodID(env,transcen_controller,"reinforce2TrustedOperation","()Z");
    if(!transcen_foreign_method||!transcen_operation_method)return JNI_FALSE;
    transform = (*env)->GetStaticMethodID(env,layer,"transformDefined","(Ljava/lang/ClassLoader;[BLjava/lang/Class;Ljava/security/ProtectionDomain;)[B");
    transform_hidden=(*env)->GetStaticMethodID(env,layer,"transformHidden","(Ljava/lang/ClassLoader;[B)[B");
    transform_early_process=(*env)->GetStaticMethodID(env,layer,"transformEarlyProcess","([B)[B");
    transform_early_thread=(*env)->GetStaticMethodID(env,layer,"transformEarlyThread","([B)[B");
    transform_early_unsafe=(*env)->GetStaticMethodID(env,layer,"transformEarlyUnsafe","([B)[B");
    capture_hidden=(*env)->GetStaticMethodID(env,layer,"captureHidden","(Ljava/lang/Class;Ljava/lang/Class;[B)V");
    generated_runtime=(*env)->GetStaticMethodID(env,layer,"generatedRuntime","(Ljava/lang/Class;)Z");
    transform_deferred=(*env)->GetStaticMethodID(env,layer,"transformDeferred","(Ljava/lang/ClassLoader;[B)[B");
    prepared_deferred=(*env)->GetStaticMethodID(env,layer,"preparedDeferred","(Ljava/lang/Class;)V");
    transcen_mirror_klass=(*env)->GetStaticMethodID(env,layer,"transcenMirrorKlass","(Ljava/lang/Class;I)J");
    if(!transform||!transform_hidden||!transform_early_process||!transform_early_thread||!transform_early_unsafe||!capture_hidden||!generated_runtime||!transcen_mirror_klass||!transform_deferred||!prepared_deferred)return JNI_FALSE;
    jmethodID warm_deferred=(*env)->GetStaticMethodID(env,layer,"warmDeferred","()V");
    if(!warm_deferred)return JNI_FALSE;
    (*env)->CallStaticVoidMethod(env,layer,warm_deferred);
    if((*env)->ExceptionCheck(env))return JNI_FALSE;

    jclass repair=(*env)->FindClass(env,"transcen/reinforced/TranscenOwnRepair");
    if(!repair)return JNI_FALSE;
    jmethodID install_baseline=(*env)->GetStaticMethodID(env,repair,"installBaseline","([B)V");
    if(!install_baseline){(*env)->DeleteLocalRef(env,repair);return JNI_FALSE;}
    (*env)->CallStaticVoidMethod(env,repair,install_baseline,baseline);
    (*env)->DeleteLocalRef(env,repair);
    if((*env)->ExceptionCheck(env))return JNI_FALSE;

    jvmtiEventCallbacks cb; memset(&cb,0,sizeof(cb)); cb.ClassFileLoadHook = load_hook; cb.ClassPrepare = prepared;cb.NativeMethodBind=transcen_bind;
    if(transcen_api.SetEventCallbacks(ti,&cb,sizeof(cb))!=JVMTI_ERROR_NONE)return JNI_FALSE;
    if(transcen_api.SetEventNotificationMode(ti,JVMTI_ENABLE,JVMTI_EVENT_CLASS_FILE_LOAD_HOOK,NULL)!=JVMTI_ERROR_NONE)return JNI_FALSE;
    if(transcen_api.SetEventNotificationMode(ti,JVMTI_ENABLE,JVMTI_EVENT_CLASS_PREPARE,NULL)!=JVMTI_ERROR_NONE)return JNI_FALSE;
    if(transcen_api.SetEventNotificationMode(ti,JVMTI_ENABLE,JVMTI_EVENT_NATIVE_METHOD_BIND,NULL)!=JVMTI_ERROR_NONE)return JNI_FALSE;
    HMODULE java = GetModuleHandleA("java.dll");
    void *target = java ? (void *)GetProcAddress(java,"Java_java_lang_ClassLoader_defineClass0") : NULL;
    MH_STATUS status = MH_Initialize();
    if (status == MH_OK || status == MH_ERROR_ALREADY_INITIALIZED) {
        status = MH_CreateHook(target,(void *)define_hook,(void **)&original_define0);
        if (status == MH_OK) status = MH_EnableHook(target);
    }
    fprintf(stderr,"[reinforced-layer] generic defineClass0 MinHook status=%d\n",status); fflush(stderr);
    if(status==MH_OK){
        status=MH_CreateHook((void *)transcen_api.DisposeEnvironment,(void *)transcen_dispose_guard,(void **)&transcen_dispose_original);
        if(status==MH_OK)status=MH_EnableHook((void *)transcen_api.DisposeEnvironment);
        fprintf(stderr,"[transcen-main] Own JVMTI environment lifetime guard status=%d\n",status);
    }
    if(status==MH_OK){
        void *writer=(void *)GetProcAddress(GetModuleHandleA("kernel32.dll"),"WriteProcessMemory");
        status=MH_CreateHook(writer,(void *)transcen_write_guard,(void **)&transcen_write_original);
        if(status==MH_OK)status=MH_EnableHook(writer);
        fprintf(stderr,"[transcen-main] Own JVMTI environment memory guard status=%d\n",status);
    }
    if(status==MH_OK){
        status=MH_CreateHook((void *)transcen_api.SetEventCallbacks,(void *)transcen_callbacks_guard,(void **)&transcen_callbacks_original);
        if(status==MH_OK)status=MH_EnableHook((void *)transcen_api.SetEventCallbacks);
        fprintf(stderr,"[transcen-main] Own JVMTI callback integrity guard status=%d\n",status);
    }
    if(status==MH_OK){
        status=MH_CreateHook((void *)transcen_api.SetEventNotificationMode,(void *)transcen_mode_guard,(void **)&transcen_mode_original);
        if(status==MH_OK)status=MH_EnableHook((void *)transcen_api.SetEventNotificationMode);
        fprintf(stderr,"[transcen-main] Own JVMTI event integrity guard status=%d\n",status);
    }
    if (status != MH_OK || !reinforce2_install(&transcen_api, transcen_environment_owned,transcen_native_origin)) return JNI_FALSE;
    jmethodID install_service_policy = (*env)->GetStaticMethodID(env, layer,
            "installServiceTransformPolicy", "(Ljava/lang/Class;)V");
    if (!install_service_policy) return JNI_FALSE;
    (*env)->CallStaticVoidMethod(env, layer, install_service_policy, self);
    if ((*env)->ExceptionCheck(env)) return JNI_FALSE;
    jmethodID install_thread_policy = (*env)->GetStaticMethodID(env, layer, "installThreadStartPolicy", "()V");
    if (!install_thread_policy) return JNI_FALSE;
    (*env)->CallStaticVoidMethod(env, layer, install_thread_policy);
    (*env)->DeleteLocalRef(env, lc);
    return (*env)->ExceptionCheck(env) ? JNI_FALSE : JNI_TRUE;
}
JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)reserved; JNIEnv *env = NULL;
    transcen_vm=vm;
    transcen_get_env=(*vm)->GetEnv;
    if (transcen_get_env(vm,(void **)&env,JNI_VERSION_1_8) != JNI_OK) return JNI_ERR;
    if (transcen_get_env(vm,(void **)&ti,JVMTI_VERSION_1_2) != JNI_OK) return JNI_ERR;
    memcpy(&transcen_api,*ti,sizeof(transcen_api));
    memcpy(transcen_retransform_entry,(void *)transcen_api.RetransformClasses,sizeof(transcen_retransform_entry));
    jvmtiCapabilities caps; memset(&caps,0,sizeof(caps)); caps.can_tag_objects = 1; caps.can_generate_all_class_hook_events = 1;caps.can_retransform_classes=1;caps.can_generate_native_method_bind_events=1;
    caps.can_get_bytecodes=1;caps.can_get_constant_pool=1;caps.can_redefine_classes=1;
    if (transcen_api.AddCapabilities(ti,&caps)) return JNI_ERR;
    LARGE_INTEGER nonce;QueryPerformanceCounter(&nonce);transcen_salt=(uint64_t)nonce.QuadPart^((uint64_t)GetCurrentProcessId()<<32);
    jclass uuid=(*env)->FindClass(env,"java/util/UUID");if(!uuid)return JNI_ERR;transcen_uuid_most=(*env)->GetFieldID(env,uuid,"mostSigBits","J");transcen_uuid_least=(*env)->GetFieldID(env,uuid,"leastSigBits","J");(*env)->DeleteLocalRef(env,uuid);if(!transcen_uuid_most||!transcen_uuid_least)return JNI_ERR;
    tls = TlsAlloc();transcen_retransform_tls=TlsAlloc();
    if(tls==TLS_OUT_OF_INDEXES||transcen_retransform_tls==TLS_OUT_OF_INDEXES)return JNI_ERR;
    jclass boot = (*env)->FindClass(env,"transcen/boot/ReinforcedBoot");
    JNINativeMethod method = {"start","(Ljava/lang/String;[B)Z",(void *)start};
    if (!boot || (*env)->RegisterNatives(env,boot,&method,1) != JNI_OK) return JNI_ERR;
    (*env)->DeleteLocalRef(env,boot); return JNI_VERSION_1_8;
}

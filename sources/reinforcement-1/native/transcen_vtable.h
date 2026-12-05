typedef struct {void **slot;void *expected;} transcen_slot;
static transcen_slot transcen_slots[32];
static size_t transcen_slot_count;
static SRWLOCK transcen_slots_lock=SRWLOCK_INIT;
static int transcen_memory(const void *address,size_t size,int write){
    MEMORY_BASIC_INFORMATION info;if(!address||!VirtualQuery(address,&info,sizeof(info))||info.State!=MEM_COMMIT||(info.Protect&(PAGE_GUARD|PAGE_NOACCESS)))return 0;
    uintptr_t start=(uintptr_t)address,end=(uintptr_t)info.BaseAddress+info.RegionSize;if(size>end-start)return 0;
    if(write&&!(info.Protect&(PAGE_READWRITE|PAGE_WRITECOPY|PAGE_EXECUTE_READWRITE|PAGE_EXECUTE_WRITECOPY)))return 0;
    return 1;
}
static uintptr_t transcen_export(HMODULE vm,const char *name){uintptr_t *p=(uintptr_t *)GetProcAddress(vm,name);return transcen_memory(p,sizeof(*p),0)?*p:0;}
static int transcen_vm_struct(HMODULE vm,const char *owner,const char *field,uintptr_t *offset,void **address){
    uintptr_t table=reinforce2_saved_hotspot_vm_structs();
    if(!table)table=transcen_export(vm,"gHotSpotVMStructs");
    uintptr_t stride=transcen_export(vm,"gHotSpotVMStructEntryArrayStride"),to=transcen_export(vm,"gHotSpotVMStructEntryTypeNameOffset"),fo=transcen_export(vm,"gHotSpotVMStructEntryFieldNameOffset"),oo=transcen_export(vm,"gHotSpotVMStructEntryOffsetOffset"),ao=transcen_export(vm,"gHotSpotVMStructEntryAddressOffset");
    if(!table||!stride||stride>1024)return 0;
    for(size_t i=0;i<10000;i++){unsigned char *entry=(unsigned char *)(table+i*stride);if(!transcen_memory(entry,stride,0))return 0;const char *type=*(const char **)(entry+to),*name=*(const char **)(entry+fo);if(!type)return 0;
        if(name&&!strcmp(type,owner)&&!strcmp(name,field)){if(offset)*offset=*(uintptr_t *)(entry+oo);if(address)*address=*(void **)(entry+ao);return 1;}}
    return 0;
}
static uintptr_t transcen_vm_size(HMODULE vm,const char *type){
    uintptr_t table=reinforce2_saved_hotspot_vm_types();
    if(!table)table=transcen_export(vm,"gHotSpotVMTypes");
    uintptr_t stride=transcen_export(vm,"gHotSpotVMTypeEntryArrayStride"),to=transcen_export(vm,"gHotSpotVMTypeEntryTypeNameOffset"),so=transcen_export(vm,"gHotSpotVMTypeEntrySizeOffset");if(!table||!stride||stride>512)return 0;
    for(size_t i=0;i<10000;i++){unsigned char *entry=(unsigned char *)(table+i*stride);if(!transcen_memory(entry,stride,0))return 0;const char *name=*(const char **)(entry+to);if(!name)return 0;if(!strcmp(name,type))return *(uintptr_t *)(entry+so);}return 0;
}
static jlong JNICALL transcen_object_size(JNIEnv *env,jclass self,jobject object){(void)env;(void)self;jlong size=0;jvmtiEnv *e=fortress_active_env(ti);return e&&transcen_api.GetObjectSize(e,object,&size)==JVMTI_ERROR_NONE?size:0;}
static jboolean JNICALL transcen_vtable(JNIEnv *env,jclass self,jclass target,jclass donor,jstring name,jstring descriptor){
    if(!transcen_permit(env))return JNI_FALSE;
    (void)self;const char *method=(*env)->GetStringUTFChars(env,name,NULL),*desc=(*env)->GetStringUTFChars(env,descriptor,NULL);if(!method||!desc)return JNI_FALSE;
    jmethodID a=(*env)->GetMethodID(env,target,method,desc),b=(*env)->GetMethodID(env,donor,method,desc);
    (*env)->ReleaseStringUTFChars(env,name,method);(*env)->ReleaseStringUTFChars(env,descriptor,desc);if(!a||!b||(*env)->ExceptionCheck(env))return JNI_FALSE;
    HMODULE vm=GetModuleHandleA("jvm.dll");void *klass_offset_address=NULL;uintptr_t length_offset=0,base=transcen_vm_size(vm,"InstanceKlass");
    if(!transcen_vm_struct(vm,"java_lang_Class","_klass_offset",NULL,&klass_offset_address)||!transcen_memory(klass_offset_address,sizeof(int),0)||!transcen_vm_struct(vm,"Klass","_vtable_len",&length_offset,NULL)||!base)return JNI_FALSE;
    int mirror_offset=*(int *)klass_offset_address;
    if(mirror_offset<=0||mirror_offset>1024||!transcen_memory(a,sizeof(void *),0)||!transcen_memory(b,sizeof(void *),0))return JNI_FALSE;
    unsigned char *ka=(unsigned char *)(uintptr_t)(*env)->CallStaticLongMethod(env,layer,transcen_mirror_klass,target,mirror_offset);
    if((*env)->ExceptionCheck(env))return JNI_FALSE;
    unsigned char *kb=(unsigned char *)(uintptr_t)(*env)->CallStaticLongMethod(env,layer,transcen_mirror_klass,donor,mirror_offset);
    if((*env)->ExceptionCheck(env))return JNI_FALSE;
    void *am=*(void **)a,*bm=*(void **)b;
    if(!ka||!kb||am==bm||!transcen_memory(ka+length_offset,sizeof(int),0)||!transcen_memory(kb+length_offset,sizeof(int),0))return JNI_FALSE;
    int count=*(int *)(ka+length_offset),other=*(int *)(kb+length_offset);if(count<=0||count>8192||other<count)return JNI_FALSE;
    base=(base+sizeof(void *)-1)&~(sizeof(void *)-1);void **candidate=NULL;
    for(int i=0;i<count;i++){void **sa=(void **)(ka+base+i*sizeof(void *)),**sb=(void **)(kb+base+i*sizeof(void *));if(!transcen_memory(sa,sizeof(void *),1)||!transcen_memory(sb,sizeof(void *),0))return JNI_FALSE;
        if(*sa==am&&*sb==bm){if(candidate)return JNI_FALSE;candidate=sa;}}
    if(!candidate)return JNI_FALSE;
    AcquireSRWLockExclusive(&transcen_slots_lock);for(size_t i=0;i<transcen_slot_count;i++)if(transcen_slots[i].slot==candidate){ReleaseSRWLockExclusive(&transcen_slots_lock);return transcen_slots[i].expected==bm?JNI_TRUE:JNI_FALSE;}
    if(transcen_slot_count>=sizeof(transcen_slots)/sizeof(transcen_slots[0])){ReleaseSRWLockExclusive(&transcen_slots_lock);return JNI_FALSE;}
    transcen_slots[transcen_slot_count++]=(transcen_slot){candidate,bm};InterlockedExchangePointer((PVOID volatile *)candidate,bm);ReleaseSRWLockExclusive(&transcen_slots_lock);return JNI_TRUE;
}
static void JNICALL transcen_vtable_sweep(JNIEnv *env,jclass self){(void)env;(void)self;AcquireSRWLockShared(&transcen_slots_lock);for(size_t i=0;i<transcen_slot_count;i++){transcen_slot slot=transcen_slots[i];if(transcen_memory(slot.slot,sizeof(void *),1)&&*slot.slot!=slot.expected)InterlockedExchangePointer((PVOID volatile *)slot.slot,slot.expected);}ReleaseSRWLockShared(&transcen_slots_lock);}

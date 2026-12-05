typedef struct {unsigned char *data;size_t size,capacity;int failed;} transcen_inspect_buffer;
static void inspect_add(transcen_inspect_buffer *b,const void *data,size_t size){
    if(b->failed||size>1048576||b->size>1048576-size){b->failed=1;return;}
    if(b->size+size>b->capacity){
        size_t capacity=b->size+size+4096;
        unsigned char *next=realloc(b->data,capacity);
        if(!next){b->failed=1;return;}
        b->data=next;b->capacity=capacity;
    }
    if(size)memcpy(b->data+b->size,data,size);
    b->size+=size;
}
static void inspect_u1(transcen_inspect_buffer *b,unsigned int value){unsigned char v=(unsigned char)value;inspect_add(b,&v,1);}
static void inspect_u2(transcen_inspect_buffer *b,unsigned int value){unsigned char v[2]={(unsigned char)(value>>8),(unsigned char)value};inspect_add(b,v,2);}
static void inspect_u4(transcen_inspect_buffer *b,unsigned int value){unsigned char v[4]={(unsigned char)(value>>24),(unsigned char)(value>>16),(unsigned char)(value>>8),(unsigned char)value};inspect_add(b,v,4);}
static unsigned int inspect_utf8(transcen_inspect_buffer *pool,jint *count,const char *text){
    size_t length=text?strlen(text):0;
    if(length>65535||*count>=65535){pool->failed=1;return 0;}
    unsigned int index=(unsigned int)(*count)++;
    inspect_u1(pool,1);inspect_u2(pool,(unsigned int)length);inspect_add(pool,text,length);
    return index;
}
static unsigned int inspect_class(transcen_inspect_buffer *pool,jint *count,const char *name){
    unsigned int utf=inspect_utf8(pool,count,name);
    if(*count>=65535){pool->failed=1;return 0;}
    unsigned int index=(unsigned int)(*count)++;
    inspect_u1(pool,7);inspect_u2(pool,utf);return index;
}
static jbyteArray JNICALL transcen_inspect_class(JNIEnv *env,jclass self,jclass type){
    (void)self;
    if(!type||!transcen_permit(env))return NULL;
    jvmtiEnv *jenv=fortress_active_env(ti);
    if(!jenv)return NULL;
    transcen_inspect_buffer pool={0},body={0},image={0};
    jint count=0,size=0,field_count=0,method_count=0,modifiers=0;
    unsigned char *constant_pool=NULL,*code=NULL;
    jfieldID *fields=NULL;jmethodID *methods=NULL;
    char *signature=NULL,*name=NULL,*descriptor=NULL;
    jbyteArray result=NULL;jvmtiError error=JVMTI_ERROR_NONE;
    const char *stage="constant pool";
    if((error=transcen_api.GetConstantPool(jenv,type,&count,&size,&constant_pool)))goto done;
    if(count<=0||count>60000||size<=0||size>1048576)goto done;
    inspect_add(&pool,constant_pool,(size_t)size);
    if((error=transcen_api.GetClassSignature(jenv,type,&signature,NULL)))goto done;
    size_t length=signature?strlen(signature):0;
    if(length<3||signature[0]!='L'||signature[length-1]!=';')goto done;
    signature[length-1]=0;

    char *hidden_suffix=strrchr(signature+1,'.');
    if(hidden_suffix&&!strncmp(hidden_suffix,".0x",3))*hidden_suffix='+';
    unsigned int own=inspect_class(&pool,&count,signature+1);
    unsigned int parent=inspect_class(&pool,&count,"java/lang/Object");
    unsigned int code_name=inspect_utf8(&pool,&count,"Code");
    if((error=transcen_api.GetClassModifiers(jenv,type,&modifiers)))goto done;
    inspect_u2(&body,(unsigned int)modifiers);inspect_u2(&body,own);inspect_u2(&body,parent);
    inspect_u2(&body,0);
    stage="fields";
    if((error=transcen_api.GetClassFields(jenv,type,&field_count,&fields)))goto done;
    if(field_count<0||field_count>256)goto done;
    inspect_u2(&body,(unsigned int)field_count);
    for(jint i=0;i<field_count;i++){
        if((error=transcen_api.GetFieldName(jenv,type,fields[i],&name,&descriptor,NULL)))goto done;
        if((error=transcen_api.GetFieldModifiers(jenv,type,fields[i],&modifiers)))goto done;
        inspect_u2(&body,(unsigned int)modifiers);
        inspect_u2(&body,inspect_utf8(&pool,&count,name));inspect_u2(&body,inspect_utf8(&pool,&count,descriptor));inspect_u2(&body,0);
        transcen_api.Deallocate(jenv,(unsigned char *)name);name=NULL;
        transcen_api.Deallocate(jenv,(unsigned char *)descriptor);descriptor=NULL;
    }
    stage="methods";
    if((error=transcen_api.GetClassMethods(jenv,type,&method_count,&methods)))goto done;
    if(method_count<1||method_count>256)goto done;
    inspect_u2(&body,(unsigned int)method_count);
    for(jint i=0;i<method_count;i++){
        if((error=transcen_api.GetMethodName(jenv,methods[i],&name,&descriptor,NULL)))goto done;
        if((error=transcen_api.GetMethodModifiers(jenv,methods[i],&modifiers)))goto done;
        inspect_u2(&body,(unsigned int)modifiers);
        inspect_u2(&body,inspect_utf8(&pool,&count,name));inspect_u2(&body,inspect_utf8(&pool,&count,descriptor));
        transcen_api.Deallocate(jenv,(unsigned char *)name);name=NULL;
        transcen_api.Deallocate(jenv,(unsigned char *)descriptor);descriptor=NULL;
        if(modifiers&(0x0100|0x0400)){inspect_u2(&body,0);continue;}
        jint code_size=0,locals=0;
        if((error=transcen_api.GetBytecodes(jenv,methods[i],&code_size,&code)))goto done;
        if((error=transcen_api.GetMaxLocals(jenv,methods[i],&locals)))goto done;
        if(code_size<0||code_size>65535||locals<0||locals>65535)goto done;
        inspect_u2(&body,1);inspect_u2(&body,code_name);inspect_u4(&body,(unsigned int)code_size+12);
        inspect_u2(&body,65535);inspect_u2(&body,(unsigned int)locals);inspect_u4(&body,(unsigned int)code_size);
        inspect_add(&body,code,(size_t)code_size);inspect_u2(&body,0);inspect_u2(&body,0);
        transcen_api.Deallocate(jenv,code);code=NULL;
    }
    inspect_u2(&body,0);
    if(pool.failed||body.failed)goto done;
    inspect_u4(&image,0xcafebabe);inspect_u2(&image,0);inspect_u2(&image,52);inspect_u2(&image,(unsigned int)count);
    inspect_add(&image,pool.data,pool.size);inspect_add(&image,body.data,body.size);
    if(image.failed)goto done;
    result=(*env)->NewByteArray(env,(jsize)image.size);
    if(result)(*env)->SetByteArrayRegion(env,result,0,(jsize)image.size,(jbyte *)image.data);
done:
    if(error)fprintf(stderr,"[reinforce2] Read-only class inspection failed stage=%s jvmti=%d\n",stage,error);
    if(name)transcen_api.Deallocate(jenv,(unsigned char *)name);
    if(descriptor)transcen_api.Deallocate(jenv,(unsigned char *)descriptor);
    if(signature)transcen_api.Deallocate(jenv,(unsigned char *)signature);
    if(fields)transcen_api.Deallocate(jenv,(unsigned char *)fields);
    if(methods)transcen_api.Deallocate(jenv,(unsigned char *)methods);
    if(code)transcen_api.Deallocate(jenv,code);
    if(constant_pool)transcen_api.Deallocate(jenv,constant_pool);
    free(pool.data);free(body.data);free(image.data);return result;
}

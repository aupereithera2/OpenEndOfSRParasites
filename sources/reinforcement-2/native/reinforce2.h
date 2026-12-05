#ifndef TRANSCEN_REINFORCE2_H
#define TRANSCEN_REINFORCE2_H

#include <jvmti.h>

int reinforce2_install(const struct jvmtiInterface_1_ *api,
        int (*owns_environment)(jvmtiEnv *),int (*authorize_origin)(void));
jboolean JNICALL reinforce2_deny_image_bytes(JNIEnv *env, jclass owner, jbyteArray image);
jstring JNICALL reinforce2_archive_digest(JNIEnv *env, jclass owner, jstring path);
void reinforce2_reset_denied_load(void);
int reinforce2_consume_denied_load(void);
int reinforce2_deny_native_write(void *address,SIZE_T length,void *caller);
void reinforce2_audit_render_class(const char *name, jint length,
        const unsigned char *bytes, const char *phase);
jint reinforce2_disable_native(JNIEnv *env, jvmtiEnv *environment,
        const struct jvmtiInterface_1_ *api, jclass type);

#endif

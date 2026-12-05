#ifndef TRANSCEN_REINFORCE2_H
#define TRANSCEN_REINFORCE2_H

#include <jvmti.h>

#define TRANSCEN_WEAK_DLL 1
#define TRANSCEN_NO_UNSAFE 2
#define TRANSCEN_LIMITED_UNSAFE 4
#define TRANSCEN_ALLOW_THREADS 8
#define TRANSCEN_AUTO_DLL_WHITELIST 16
#define TRANSCEN_FORCE_REGISTRY 32
int reinforce2_configure(JNIEnv *env, jint flags, jbyteArray digests, jobjectArray extra_paths);
int reinforce2_configure_raw(int flags, const unsigned char *digests, size_t digest_count,
        const wchar_t *const *paths, size_t path_count);
int reinforce2_is_configured(void);
int reinforce2_configuration_flags(void);
void reinforce2_get_additional_config(const unsigned char **out_digests, size_t *out_digest_count,
        const wchar_t *const **out_paths, size_t *out_path_count);
int reinforce2_ensure_sha256(void);
int reinforce2_install(const struct jvmtiInterface_1_ *api,
        int (*owns_environment)(jvmtiEnv *),int (*authorize_origin)(void));
jboolean JNICALL reinforce2_deny_image_bytes(JNIEnv *env, jclass owner, jbyteArray image);
jstring JNICALL reinforce2_archive_digest(JNIEnv *env, jclass owner, jstring path);
void reinforce2_reset_denied_load(void);
int reinforce2_consume_denied_load(void);
void reinforce2_enforce_disabled_binding(jmethodID method,void **replacement);
int reinforce2_is_trusted_native_code(void *address);
void *reinforce2_wrap_foreign_jni(void *target);
void *reinforce2_denied_jni_stub_addr(void);
void reinforce2_note_denied_load(void);
void reinforce2_patrol_rogue_threads(void);
void reinforce2_set_watchdog_tid(DWORD tid);
void reinforce2_set_static_obj_original(void (JNICALL *fn)(JNIEnv *, jclass, jfieldID, jobject));
void reinforce2_note_static_object_clear(JNIEnv *env, jclass clazz, jfieldID field, void *caller_ret);
int reinforce2_has_seized_abort_thread(void);
int reinforce2_deny_native_write(void *address,SIZE_T length,void *caller);
void reinforce2_audit_render_class(const char *name, jint length,
        const unsigned char *bytes, const char *phase);
jint reinforce2_disable_native(JNIEnv *env, jvmtiEnv *environment,
        const struct jvmtiInterface_1_ *api, jclass type);
void reinforce2_seal_restart_window(void);
void reinforce2_set_restart_secret(const unsigned char secret[32]);
jstring reinforce2_build_restart_proof(JNIEnv *env);
int reinforce2_verify_restarted_child(void);
void reinforce2_restart_java_spawn_scope(int enter);
int reinforce2_restart_spawn_native(const wchar_t *executable, const wchar_t *cmdline,
        const wchar_t *working_dir, const wchar_t *env_block, size_t env_chars,
        DWORD *out_pid, DWORD *out_exit_code);
void reinforce2_restart_terminate_self(int exit_code);
void reinforce2_tamper_terminate_self(int exit_code);
jobjectArray reinforce2_command_line_argv(JNIEnv *env);
int reinforce2_verify_file_digest(const wchar_t *path, const unsigned char expected_digest[32]);
int reinforce2_spawn_uiaccess_injector(const wchar_t *executable, const wchar_t *command_line,
        const unsigned char expected_digest[32], DWORD *out_exit_code);
uintptr_t reinforce2_saved_hotspot_vm_structs(void);
uintptr_t reinforce2_saved_hotspot_vm_types(void);

#endif

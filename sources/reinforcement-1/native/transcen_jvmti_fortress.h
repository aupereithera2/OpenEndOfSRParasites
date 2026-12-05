#ifndef TRANSCEN_JVMTI_FORTRESS_H
#define TRANSCEN_JVMTI_FORTRESS_H

#include <windows.h>
#include <jni.h>
#include <jvmti.h>
#include <stdint.h>
#include <stddef.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include "MinHook.h"

#define FORTRESS_F_MODRM     0x00000001u
#define FORTRESS_F_IMM8      0x00000004u
#define FORTRESS_F_IMM16     0x00000008u
#define FORTRESS_F_IMM32     0x00000010u
#define FORTRESS_F_IMM64     0x00000020u
#define FORTRESS_F_DISP32    0x00000100u
#define FORTRESS_F_RELATIVE  0x00000200u
#define FORTRESS_F_ERROR     0x00001000u

#pragma pack(push, 1)
typedef struct {
    uint8_t len, p_rep, p_lock, p_seg, p_66, p_67;
    uint8_t rex, rex_w, rex_r, rex_x, rex_b;
    uint8_t opcode, opcode2;
    uint8_t modrm, modrm_mod, modrm_reg, modrm_rm;
    uint8_t sib, sib_scale, sib_index, sib_base;
    union { uint8_t imm8; uint16_t imm16; uint32_t imm32; uint64_t imm64; } imm;
    union { uint8_t disp8; uint16_t disp16; uint32_t disp32; } disp;
    uint32_t flags;
} fortress_hde64s;
#pragma pack(pop)

unsigned int hde64_disasm(const void *code, void *hs);

#define FORTRESS_JVMTI_MAGIC 0x71EEu
#define FORTRESS_ENV_MAX_SIZE 0x400u
#define FORTRESS_VTABLE_SLOTS (sizeof(struct jvmtiInterface_1_) / sizeof(void *))
#define FORTRESS_SLAB_SIZE (256u * 1024u)
#define FORTRESS_MAX_WATCHED_PROLOGUES 160

typedef jint (JNICALL *fortress_get_env_fn)(JavaVM *, void **, jint);
typedef jclass (JNICALL *fortress_jvm_define_fn)(
        JNIEnv *, const char *, jobject, const jbyte *, jsize, jobject);
typedef jclass (JNICALL *fortress_jvm_define_src_fn)(
        JNIEnv *, const char *, jobject, const jbyte *, jsize, jobject, const char *);
typedef jclass (JNICALL *fortress_jvm_define_cond_fn)(
        JNIEnv *, const char *, jobject, const jbyte *, jsize, jobject, const char *, jboolean);
typedef jclass (JNICALL *fortress_jvm_lookup_define_fn)(
        JNIEnv *, jclass, const char *, const jbyte *, jsize, jobject, jboolean, jint, jobject);
typedef jclass (JNICALL *fortress_jni_define_class_fn)(
        JNIEnv *, const char *, jobject, const jbyte *, jsize);

typedef int (*fortress_transform_cb)(
        JNIEnv *env, jvmtiEnv *j, jclass redef, jobject loader,
        const char *name, jobject pd, jint size, const unsigned char *bytes,
        jint *out_size, unsigned char **out_bytes, int use_malloc, int hidden);
typedef void (*fortress_prepared_cb)(JNIEnv *env, jclass type);
typedef int (*fortress_env_owned_cb)(jvmtiEnv *env);

typedef struct fortress_define_frame {
    struct fortress_define_frame *prev;
    int active;
    int cflh_delivered;
    int cflh_transformed;
    int skip_cflh_transform;
} fortress_define_frame;

typedef struct {
    void *target;
    uint8_t expected[16];
    uint8_t size;
    int active;
} fortress_watched_prologue;

typedef struct {
    uintptr_t own_base;
    size_t own_size;
    uintptr_t jvm_base;
    size_t jvm_size;

    uint8_t *disk_buf;
    size_t disk_size;
    uint64_t disk_image_base;
    int64_t reloc_delta;
    uint32_t num_sections;
    uint32_t section_off;
    uint32_t pdata_rva;
    uint32_t pdata_size;
    uint32_t reloc_rva;
    uint32_t reloc_size;
    uint32_t data_rva;
    uint32_t data_size;

    uint8_t *exec_slab;
    size_t slab_used;
    size_t slab_cap;

    struct jvmtiInterface_1_ jvm_clean_vtable;
    struct jvmtiInterface_1_ private_vtable;
    struct jvmtiInterface_1_ bad_vtable;
    void **jvm_vtable_mem;
    int vtable_valid;

    uint8_t bad_env_mem[FORTRESS_ENV_MAX_SIZE];
    uint8_t stealth_env_mem[FORTRESS_ENV_MAX_SIZE];
    int stealth_valid;

    size_t env_size;
    size_t off_magic;
    size_t off_version;
    size_t off_next;
    size_t off_is_retransformable;
    size_t off_callbacks;
    size_t off_event_enable;
    size_t off_caps;
    uint64_t expected_enable_mask;
    jvmtiCapabilities saved_caps;
    int layout_valid;

    jvmtiEnv *volatile *head_env_slot;
    jvmtiEnv *primary_ti;
    JavaVM *vm;

    fortress_get_env_fn orig_get_env;
    fortress_get_env_fn clean_get_env;
    void *target_get_env;
    fortress_get_env_fn orig_deep_get_jvmti;
    void *target_deep_get_jvmti;

    jvmtiError (JNICALL *orig_redefine)(jvmtiEnv *, jint, const jvmtiClassDefinition *);
    jvmtiError (JNICALL *orig_retransform)(jvmtiEnv *, jint, const jclass *);
    jvmtiError (JNICALL *orig_set_callbacks)(jvmtiEnv *, const jvmtiEventCallbacks *, jint);
    jvmtiError (JNICALL *orig_set_event_mode)(jvmtiEnv *, jvmtiEventMode, jvmtiEvent, jthread, ...);
    jvmtiError (JNICALL *orig_add_caps)(jvmtiEnv *, const jvmtiCapabilities *);
    jvmtiError (JNICALL *orig_dispose_env)(jvmtiEnv *);
    jvmtiError (JNICALL *orig_get_bytecodes)(jvmtiEnv *, jmethodID, jint *, unsigned char **);
    jvmtiError (JNICALL *orig_get_const_pool)(jvmtiEnv *, jclass, jint *, jint *, unsigned char **);
    volatile LONG jvmti_exec_blocked_count;

    fortress_jvm_define_fn orig_define;
    void *target_define;
    fortress_jvm_define_src_fn orig_define_src;
    void *target_define_src;
    fortress_jvm_define_cond_fn orig_define_cond;
    void *target_define_cond;
    fortress_jvm_lookup_define_fn orig_lookup_define;
    void *target_lookup_define;
    fortress_jni_define_class_fn orig_jni_define;
    void *target_jni_define;

    void (JNICALL *expected_cflh_primary)(jvmtiEnv *, JNIEnv *, jclass, jobject, const char *,
            jobject, jint, const unsigned char *, jint *, unsigned char **);
    void (JNICALL *expected_cflh_linkage)(jvmtiEnv *, JNIEnv *, jclass, jobject, const char *,
            jobject, jint, const unsigned char *, jint *, unsigned char **);
    void (JNICALL *expected_prepare)(jvmtiEnv *, JNIEnv *, jthread, jclass);
    void (JNICALL *expected_bind)(jvmtiEnv *, JNIEnv *, jthread, jmethodID, void *, void **);
    jvmtiEnv *(*get_linkage_env_cb)(void);
    jvmtiEnv *(*get_pending_env_cb)(void);
    int (*is_primary_cflh_retired_cb)(void);
    fortress_env_owned_cb is_owned_cb;
    fortress_transform_cb transform_cb;
    fortress_prepared_cb prepared_cb;
    int (*permits_jni_cb)(JNIEnv *);
    jobject (*get_loader_from_class_cb)(JNIEnv *, jclass);
    int (*is_trusted_code_cb)(void *);
    void (*patrol_threads_cb)(void);
    void (*set_watchdog_tid_cb)(DWORD);

    DWORD own_getenv_tls;
    DWORD define_frame_tls;
    DWORD hidden_define0_tls;
    DWORD denied_getenv_tls;

    volatile LONG isolation_active;
    volatile LONG native_cflh_compromised;
    volatile LONG cflh_fallback_count;
    volatile LONG getenv_blocked_count;
    volatile LONG repairs_count;
    volatile LONG cycles_broken_count;
    volatile LONG rogue_envs_purged_count;
    volatile LONG vtable_repairs_count;
    volatile LONG watchdog_running;
    volatile LONG watchdog_stop;
    HANDLE watchdog_thread;

    fortress_watched_prologue watched[FORTRESS_MAX_WATCHED_PROLOGUES];
    size_t watched_count;
    SRWLOCK lock;
} fortress_state_t;

static fortress_state_t g_fortress = {
    .own_getenv_tls = TLS_OUT_OF_INDEXES,
    .define_frame_tls = TLS_OUT_OF_INDEXES,
    .hidden_define0_tls = TLS_OUT_OF_INDEXES,
    .denied_getenv_tls = TLS_OUT_OF_INDEXES,
    .lock = SRWLOCK_INIT
};

static int fortress_mem_readable(const void *addr, size_t len) {
    if (!addr || !len) return 0;
    MEMORY_BASIC_INFORMATION mbi;
    uintptr_t cur = (uintptr_t)addr;
    size_t rem = len;
    while (rem) {
        if (!VirtualQuery((const void *)cur, &mbi, sizeof(mbi))) return 0;
        if (mbi.State != MEM_COMMIT || (mbi.Protect & (PAGE_NOACCESS | PAGE_GUARD))) return 0;
        size_t avail = mbi.RegionSize - (cur - (uintptr_t)mbi.BaseAddress);
        size_t step = rem < avail ? rem : avail;
        if (!step) return 0;
        cur += step;
        rem -= step;
    }
    return 1;
}

static int fortress_mem_writable(const void *addr, size_t len) {
    if (!addr || !len) return 0;
    MEMORY_BASIC_INFORMATION mbi;
    if (!VirtualQuery(addr, &mbi, sizeof(mbi))) return 0;
    if (mbi.State != MEM_COMMIT) return 0;
    if (!(mbi.Protect & (PAGE_READWRITE | PAGE_WRITECOPY | PAGE_EXECUTE_READWRITE | PAGE_EXECUTE_WRITECOPY)))
        return 0;
    size_t avail = mbi.RegionSize - ((uintptr_t)addr - (uintptr_t)mbi.BaseAddress);
    return len <= avail;
}

static int fortress_in_jvm(const void *ptr) {
    uintptr_t p = (uintptr_t)ptr;
    return g_fortress.jvm_base && p >= g_fortress.jvm_base &&
           (p - g_fortress.jvm_base) < g_fortress.jvm_size;
}

static int fortress_in_own(const void *ptr) {
    uintptr_t p = (uintptr_t)ptr;
    return g_fortress.own_base && p >= g_fortress.own_base &&
           (p - g_fortress.own_base) < g_fortress.own_size;
}

static int fortress_in_slab(const void *ptr) {
    uintptr_t p = (uintptr_t)ptr;
    uintptr_t base = (uintptr_t)g_fortress.exec_slab;
    return base && p >= base && (p - base) < g_fortress.slab_cap;
}

static int fortress_is_exec_caller_allowed(void *ret_addr) {
    if (!InterlockedCompareExchange(&g_fortress.isolation_active, 0, 0)) return 1;
    if (g_fortress.own_getenv_tls != TLS_OUT_OF_INDEXES &&
            TlsGetValue(g_fortress.own_getenv_tls) != NULL) {
        return 1;
    }
    if (fortress_in_own(ret_addr) || fortress_in_slab(ret_addr)) return 1;
    return 0;
}

static int fortress_is_trusted_caller(void *ret_addr) {
    if (g_fortress.own_getenv_tls != TLS_OUT_OF_INDEXES &&
            TlsGetValue(g_fortress.own_getenv_tls) != NULL) {
        return 1;
    }
    if (fortress_in_own(ret_addr) || fortress_in_slab(ret_addr)) return 1;
    return 0;
}

static uint32_t fortress_rva_to_off(uint32_t rva) {
    if (!g_fortress.disk_buf || g_fortress.section_off +
            (size_t)g_fortress.num_sections * sizeof(IMAGE_SECTION_HEADER) > g_fortress.disk_size) {
        return UINT32_MAX;
    }
    const IMAGE_SECTION_HEADER *sec =
        (const IMAGE_SECTION_HEADER *)(g_fortress.disk_buf + g_fortress.section_off);
    if (rva < sec[0].VirtualAddress && rva < g_fortress.disk_size) return rva;
    for (uint32_t i = 0; i < g_fortress.num_sections; i++) {
        uint32_t va = sec[i].VirtualAddress;
        uint32_t raw_sz = sec[i].SizeOfRawData;
        uint32_t span = sec[i].Misc.VirtualSize > raw_sz ? sec[i].Misc.VirtualSize : raw_sz;
        if (rva >= va && rva - va < span) {
            uint32_t rel = rva - va;
            if (rel >= raw_sz) return UINT32_MAX;
            uint64_t foff = (uint64_t)sec[i].PointerToRawData + rel;
            return foff < g_fortress.disk_size ? (uint32_t)foff : UINT32_MAX;
        }
    }
    return UINT32_MAX;
}

static int fortress_read_pristine(uintptr_t mem_addr, void *out, size_t len) {
    if (!g_fortress.disk_buf || !fortress_in_jvm((const void *)mem_addr) || !len) return 0;
    uintptr_t rva = mem_addr - g_fortress.jvm_base;
    if (rva + len > g_fortress.jvm_size) return 0;
    uint32_t foff = fortress_rva_to_off((uint32_t)rva);
    if (foff == UINT32_MAX || (size_t)foff + len > g_fortress.disk_size) return 0;
    memcpy(out, g_fortress.disk_buf + foff, len);

    if (g_fortress.reloc_delta == 0 || !g_fortress.reloc_rva || !g_fortress.reloc_size) return 1;
    uint32_t reloc_off = fortress_rva_to_off(g_fortress.reloc_rva);
    if (reloc_off == UINT32_MAX || (size_t)reloc_off + g_fortress.reloc_size > g_fortress.disk_size)
        return 1;

    const uint8_t *rel_base = g_fortress.disk_buf + reloc_off;
    size_t pos = 0;
    uint32_t rva_lo = (uint32_t)rva;
    uint32_t rva_hi = (uint32_t)(rva + len);
    while (pos + sizeof(IMAGE_BASE_RELOCATION) <= g_fortress.reloc_size) {
        const IMAGE_BASE_RELOCATION *blk = (const IMAGE_BASE_RELOCATION *)(rel_base + pos);
        if (blk->SizeOfBlock < sizeof(IMAGE_BASE_RELOCATION) ||
                pos + blk->SizeOfBlock > g_fortress.reloc_size) {
            break;
        }
        uint32_t blk_start = blk->VirtualAddress;
        uint32_t blk_end = blk_start + 0x1008u;
        if (blk_end > rva_lo && blk_start < rva_hi) {
            size_t count = (blk->SizeOfBlock - sizeof(IMAGE_BASE_RELOCATION)) / sizeof(uint16_t);
            const uint16_t *entries = (const uint16_t *)(blk + 1);
            for (size_t i = 0; i < count; i++) {
                uint16_t e = entries[i];
                uint16_t type = (uint16_t)(e >> 12);
                uint32_t item_rva = blk_start + (e & 0x0FFFu);
                if (type == IMAGE_REL_BASED_DIR64) {
                    if (item_rva + 8u > rva_lo && item_rva < rva_hi) {
                        uint32_t item_foff = fortress_rva_to_off(item_rva);
                        if (item_foff != UINT32_MAX && (size_t)item_foff + 8u <= g_fortress.disk_size) {
                            uint64_t val = 0;
                            memcpy(&val, g_fortress.disk_buf + item_foff, 8);
                            val = (uint64_t)((int64_t)val + g_fortress.reloc_delta);
                            const uint8_t *src_b = (const uint8_t *)&val;
                            for (size_t b = 0; b < 8; b++) {
                                uint32_t byte_rva = item_rva + (uint32_t)b;
                                if (byte_rva >= rva_lo && byte_rva < rva_hi) {
                                    ((uint8_t *)out)[byte_rva - rva_lo] = src_b[b];
                                }
                            }
                        }
                    }
                }
            }
        }
        pos += blk->SizeOfBlock;
    }
    return 1;
}

static int fortress_unwind_chains_to_range(uint32_t unwind_rva, uint32_t root_begin, uint32_t cur_end) {
    uint32_t u_rva = unwind_rva;
    for (int hop = 0; hop < 8; hop++) {
        uint32_t uoff = fortress_rva_to_off(u_rva);
        if (uoff == UINT32_MAX || (size_t)uoff + 4u > g_fortress.disk_size) return 0;
        const uint8_t *ui = g_fortress.disk_buf + uoff;
        uint8_t flags = (uint8_t)((ui[0] >> 3) & 0x1Fu);
        if ((flags & 0x04u) == 0) return 0;
        uint8_t code_count = ui[2];
        size_t chain_off = (size_t)uoff + 4u + (((size_t)code_count + 1u) & ~(size_t)1u) * 2u;
        if (chain_off + sizeof(IMAGE_RUNTIME_FUNCTION_ENTRY) > g_fortress.disk_size) return 0;
        IMAGE_RUNTIME_FUNCTION_ENTRY chain;
        memcpy(&chain, g_fortress.disk_buf + chain_off, sizeof(chain));
        if (chain.BeginAddress >= root_begin && chain.BeginAddress < cur_end) return 1;
        u_rva = chain.UnwindInfoAddress;
    }
    return 0;
}

static int fortress_lookup_pdata(uint32_t rva, uint32_t *out_begin, uint32_t *out_end) {
    if (!g_fortress.pdata_rva || !g_fortress.pdata_size) return 0;
    uint32_t off = fortress_rva_to_off(g_fortress.pdata_rva);
    if (off == UINT32_MAX || (size_t)off + g_fortress.pdata_size > g_fortress.disk_size) return 0;
    const IMAGE_RUNTIME_FUNCTION_ENTRY *rf =
        (const IMAGE_RUNTIME_FUNCTION_ENTRY *)(g_fortress.disk_buf + off);
    size_t count = g_fortress.pdata_size / sizeof(IMAGE_RUNTIME_FUNCTION_ENTRY);
    for (size_t i = 0; i < count; i++) {
        if (rf[i].BeginAddress <= rva && rva < rf[i].EndAddress) {
            uint32_t merged_begin = rf[i].BeginAddress;
            uint32_t merged_end = rf[i].EndAddress;

            if (rva == merged_begin) {
                for (size_t j = i + 1; j < count; j++) {
                    if (rf[j].BeginAddress != merged_end) break;
                    if (!fortress_unwind_chains_to_range(rf[j].UnwindInfoAddress, merged_begin, merged_end)) {
                        break;
                    }
                    merged_end = rf[j].EndAddress;
                }
            }
            if (out_begin) *out_begin = merged_begin;
            if (out_end) *out_end = merged_end;
            return 1;
        }
    }
    return 0;
}

static int fortress_alloc_near_slab(void) {
    if (g_fortress.exec_slab) return 1;
    uintptr_t base = g_fortress.jvm_base;
    uintptr_t min_addr = base > 0x58000000ULL ? (base - 0x58000000ULL) : 0x10000ULL;
    uintptr_t max_addr = base + 0x58000000ULL;
    if (max_addr < base) max_addr = UINTPTR_MAX - FORTRESS_SLAB_SIZE;

    SYSTEM_INFO si;
    GetSystemInfo(&si);
    uintptr_t gran = si.dwAllocationGranularity ? si.dwAllocationGranularity : 0x10000u;

    for (int dir = 0; dir < 2; dir++) {
        uintptr_t cur = (base / gran) * gran;
        while (dir == 0 ? (cur > min_addr + gran) : (cur < max_addr - FORTRESS_SLAB_SIZE)) {
            if (dir == 0) cur -= gran; else cur += gran;
            MEMORY_BASIC_INFORMATION mbi;
            if (!VirtualQuery((const void *)cur, &mbi, sizeof(mbi))) {
                if (dir == 0 && cur > min_addr + 0x100000u) cur -= 0x100000u;
                else break;
                continue;
            }
            if (mbi.State == MEM_FREE && mbi.RegionSize >= FORTRESS_SLAB_SIZE) {
                uintptr_t try_addr = ((uintptr_t)mbi.BaseAddress + gran - 1u) & ~(gran - 1u);
                if (try_addr >= (uintptr_t)mbi.BaseAddress &&
                        try_addr + FORTRESS_SLAB_SIZE <= (uintptr_t)mbi.BaseAddress + mbi.RegionSize) {
                    void *p = VirtualAlloc((void *)try_addr, FORTRESS_SLAB_SIZE,
                            MEM_COMMIT | MEM_RESERVE, PAGE_EXECUTE_READWRITE);
                    if (p) {
                        g_fortress.exec_slab = (uint8_t *)p;
                        g_fortress.slab_used = 0;
                        g_fortress.slab_cap = FORTRESS_SLAB_SIZE;
                        return 1;
                    }
                }
            }
            if (dir == 0) {
                if ((uintptr_t)mbi.AllocationBase <= min_addr) break;
                cur = ((uintptr_t)mbi.AllocationBase / gran) * gran;
            } else {
                uintptr_t next = ((uintptr_t)mbi.BaseAddress + mbi.RegionSize + gran - 1u) & ~(gran - 1u);
                if (next <= cur) break;
                cur = next;
            }
        }
    }
    return 0;
}

static void *fortress_clone_fn_redirect(void *fn_addr, void *redirect_from, void *redirect_to) {
    if (!fortress_in_jvm(fn_addr) || !fortress_alloc_near_slab()) return NULL;
    uint32_t rva = (uint32_t)((uintptr_t)fn_addr - g_fortress.jvm_base);
    uint32_t begin_rva = 0, end_rva = 0;
    if (!fortress_lookup_pdata(rva, &begin_rva, &end_rva) || begin_rva != rva) return NULL;
    uint32_t fn_size = end_rva - begin_rva;
    if (fn_size == 0 || fn_size > 8192) return NULL;

    size_t aligned = (g_fortress.slab_used + 15u) & ~(size_t)15u;
    if (aligned + fn_size > g_fortress.slab_cap) return NULL;

    uint8_t *dst = g_fortress.exec_slab + aligned;
    uintptr_t orig_start = g_fortress.jvm_base + begin_rva;
    uintptr_t orig_end = g_fortress.jvm_base + end_rva;
    if (!fortress_read_pristine(orig_start, dst, fn_size)) return NULL;

    uint32_t pos = 0;
    while (pos < fn_size) {
        fortress_hde64s hs;
        memset(&hs, 0, sizeof(hs));
        unsigned int ilen = hde64_disasm(dst + pos, &hs);
        if (!ilen || pos + ilen > fn_size || (hs.flags & 0x0001F000u) ||
                hs.p_67 || hs.opcode == 0xC4 || hs.opcode == 0xC5 || hs.opcode == 0x62) {
            return NULL;
        }
        if (hs.opcode == 0xFF && hs.modrm_mod == 3 && hs.modrm_reg == 4) {
            return NULL;
        }
        uintptr_t orig_next = orig_start + pos + ilen;
        uintptr_t dst_next = (uintptr_t)dst + pos + ilen;

        if ((hs.flags & FORTRESS_F_MODRM) && hs.modrm_mod == 0 && hs.modrm_rm == 5) {
            uint32_t imm_bytes = (hs.flags & FORTRESS_F_IMM8) ? 1u
                               : (hs.flags & FORTRESS_F_IMM16) ? 2u
                               : (hs.flags & FORTRESS_F_IMM32) ? 4u
                               : (hs.flags & FORTRESS_F_IMM64) ? 8u : 0u;
            if (ilen < imm_bytes + 5u) return NULL;
            uint32_t disp_off = ilen - imm_bytes - 4u;
            int32_t old_disp = 0;
            memcpy(&old_disp, dst + pos + disp_off, 4);
            uintptr_t target = orig_next + (intptr_t)old_disp;
            intptr_t new_disp = (intptr_t)target - (intptr_t)dst_next;
            if (new_disp < INT32_MIN || new_disp > INT32_MAX) return NULL;
            int32_t d32 = (int32_t)new_disp;
            memcpy(dst + pos + disp_off, &d32, 4);
        } else if (hs.flags & FORTRESS_F_RELATIVE) {
            if (hs.flags & FORTRESS_F_IMM8) {
                uintptr_t target = orig_next + (intptr_t)(int8_t)hs.imm.imm8;
                if (target < orig_start || target >= orig_end) return NULL;
            } else if (hs.flags & FORTRESS_F_IMM32) {
                if (ilen < 4u) return NULL;
                uint32_t rel_off = ilen - 4u;
                int32_t old_rel = (int32_t)hs.imm.imm32;
                uintptr_t target = orig_next + (intptr_t)old_rel;
                if (target < orig_start || target >= orig_end) {
                    if (redirect_from && redirect_to && target == (uintptr_t)redirect_from) {
                        target = (uintptr_t)redirect_to;
                    }
                    intptr_t new_rel = (intptr_t)target - (intptr_t)dst_next;
                    if (new_rel < INT32_MIN || new_rel > INT32_MAX) return NULL;
                    int32_t r32 = (int32_t)new_rel;
                    memcpy(dst + pos + rel_off, &r32, 4);
                }
            }
        }
        pos += ilen;
    }

    g_fortress.slab_used = aligned + fn_size;
    FlushInstructionCache(GetCurrentProcess(), dst, fn_size);
    return (void *)dst;
}

static void *fortress_clone_fn(void *fn_addr) {
    return fortress_clone_fn_redirect(fn_addr, NULL, NULL);
}

static int fortress_init_disk_jvm(void) {
    if (g_fortress.disk_buf && g_fortress.jvm_base) return 1;
    HMODULE hJvm = GetModuleHandleW(L"jvm.dll");
    if (!hJvm) return 0;
    if (!fortress_mem_readable(hJvm, sizeof(IMAGE_DOS_HEADER))) return 0;
    const IMAGE_DOS_HEADER *mdos = (const IMAGE_DOS_HEADER *)hJvm;
    if (mdos->e_magic != IMAGE_DOS_SIGNATURE) return 0;
    const IMAGE_NT_HEADERS64 *mnt = (const IMAGE_NT_HEADERS64 *)((const uint8_t *)hJvm + mdos->e_lfanew);
    if (!fortress_mem_readable(mnt, sizeof(*mnt)) || mnt->Signature != IMAGE_NT_SIGNATURE ||
            mnt->OptionalHeader.Magic != IMAGE_NT_OPTIONAL_HDR64_MAGIC) {
        return 0;
    }
    g_fortress.jvm_base = (uintptr_t)hJvm;
    g_fortress.jvm_size = mnt->OptionalHeader.SizeOfImage;

    wchar_t *path = (wchar_t *)HeapAlloc(GetProcessHeap(), 0, 32768 * sizeof(wchar_t));
    if (!path) return 0;
    DWORD plen = GetModuleFileNameW(hJvm, path, 32768);
    if (!plen || plen >= 32768) {
        HeapFree(GetProcessHeap(), 0, path);
        return 0;
    }
    HANDLE file = CreateFileW(path, GENERIC_READ,
            FILE_SHARE_READ | FILE_SHARE_WRITE | FILE_SHARE_DELETE,
            NULL, OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
    HeapFree(GetProcessHeap(), 0, path);
    if (file == INVALID_HANDLE_VALUE) return 0;
    LARGE_INTEGER fsize;
    if (!GetFileSizeEx(file, &fsize) || fsize.QuadPart <= 0 || fsize.QuadPart > 256LL * 1024 * 1024) {
        CloseHandle(file);
        return 0;
    }
    uint8_t *buf = (uint8_t *)HeapAlloc(GetProcessHeap(), 0, (size_t)fsize.QuadPart);
    if (!buf) {
        CloseHandle(file);
        return 0;
    }
    size_t total = 0;
    while (total < (size_t)fsize.QuadPart) {
        DWORD chunk = 0;
        DWORD want = (DWORD)((size_t)fsize.QuadPart - total > 0x100000u ? 0x100000u : (size_t)fsize.QuadPart - total);
        if (!ReadFile(file, buf + total, want, &chunk, NULL) || chunk == 0) {
            HeapFree(GetProcessHeap(), 0, buf);
            CloseHandle(file);
            return 0;
        }
        total += chunk;
    }
    CloseHandle(file);

    const IMAGE_DOS_HEADER *ddos = (const IMAGE_DOS_HEADER *)buf;
    if (total < sizeof(IMAGE_DOS_HEADER) || ddos->e_magic != IMAGE_DOS_SIGNATURE ||
            (size_t)ddos->e_lfanew + sizeof(IMAGE_NT_HEADERS64) > total) {
        HeapFree(GetProcessHeap(), 0, buf);
        return 0;
    }
    const IMAGE_NT_HEADERS64 *dnt = (const IMAGE_NT_HEADERS64 *)(buf + ddos->e_lfanew);
    if (dnt->Signature != IMAGE_NT_SIGNATURE || dnt->OptionalHeader.Magic != IMAGE_NT_OPTIONAL_HDR64_MAGIC) {
        HeapFree(GetProcessHeap(), 0, buf);
        return 0;
    }

    g_fortress.disk_buf = buf;
    g_fortress.disk_size = total;
    g_fortress.disk_image_base = dnt->OptionalHeader.ImageBase;
    g_fortress.reloc_delta = (int64_t)((uint64_t)g_fortress.jvm_base - g_fortress.disk_image_base);
    g_fortress.num_sections = dnt->FileHeader.NumberOfSections;
    g_fortress.section_off = (uint32_t)(ddos->e_lfanew + 4u + sizeof(IMAGE_FILE_HEADER) +
            dnt->FileHeader.SizeOfOptionalHeader);
    g_fortress.pdata_rva = dnt->OptionalHeader.DataDirectory[IMAGE_DIRECTORY_ENTRY_EXCEPTION].VirtualAddress;
    g_fortress.pdata_size = dnt->OptionalHeader.DataDirectory[IMAGE_DIRECTORY_ENTRY_EXCEPTION].Size;
    g_fortress.reloc_rva = dnt->OptionalHeader.DataDirectory[IMAGE_DIRECTORY_ENTRY_BASERELOC].VirtualAddress;
    g_fortress.reloc_size = dnt->OptionalHeader.DataDirectory[IMAGE_DIRECTORY_ENTRY_BASERELOC].Size;

    const IMAGE_SECTION_HEADER *sec =
        (const IMAGE_SECTION_HEADER *)(buf + g_fortress.section_off);
    for (uint32_t i = 0; i < g_fortress.num_sections; i++) {
        if (memcmp(sec[i].Name, ".data", 5) == 0) {
            g_fortress.data_rva = sec[i].VirtualAddress;
            g_fortress.data_size = sec[i].Misc.VirtualSize;
            break;
        }
    }
    return 1;
}

static void fortress_note_denied_jvmti(void) {
    if (g_fortress.denied_getenv_tls != TLS_OUT_OF_INDEXES) {
        TlsSetValue(g_fortress.denied_getenv_tls, (void *)1);
    }
}

static void fortress_reset_denied_jvmti(void) {
    if (g_fortress.denied_getenv_tls != TLS_OUT_OF_INDEXES) {
        TlsSetValue(g_fortress.denied_getenv_tls, NULL);
    }
}

static int fortress_consume_denied_jvmti(void) {
    if (g_fortress.denied_getenv_tls == TLS_OUT_OF_INDEXES) return 0;
    int denied = TlsGetValue(g_fortress.denied_getenv_tls) != NULL;
    if (denied) TlsSetValue(g_fortress.denied_getenv_tls, NULL);
    return denied;
}

static jvmtiError JNICALL fortress_bad_generic(jvmtiEnv *env, ...) {
    (void)env;
    fortress_note_denied_jvmti();
    return JVMTI_ERROR_ACCESS_DENIED;
}
static jvmtiError JNICALL fortress_bad_get_phase(jvmtiEnv *env, jvmtiPhase *phase_ptr) {
    (void)env;
    if (phase_ptr) *phase_ptr = JVMTI_PHASE_LIVE;
    return JVMTI_ERROR_NONE;
}
static jvmtiError JNICALL fortress_bad_get_version(jvmtiEnv *env, jint *version_ptr) {
    (void)env;
    if (version_ptr) *version_ptr = JVMTI_VERSION_1_2;
    return JVMTI_ERROR_NONE;
}
static jvmtiError JNICALL fortress_bad_get_caps(jvmtiEnv *env, jvmtiCapabilities *caps) {
    (void)env;
    if (caps) memset(caps, 0, sizeof(*caps));
    return JVMTI_ERROR_NONE;
}
static jvmtiError JNICALL fortress_bad_get_loaded(jvmtiEnv *env, jint *count_ptr, jclass **classes_ptr) {
    (void)env;
    fortress_note_denied_jvmti();
    if (count_ptr) *count_ptr = 0;
    if (classes_ptr) *classes_ptr = NULL;
    return JVMTI_ERROR_ACCESS_DENIED;
}
static jvmtiError JNICALL fortress_bad_get_cl_classes(jvmtiEnv *env, jobject cl, jint *count_ptr, jclass **classes_ptr) {
    (void)env; (void)cl;
    fortress_note_denied_jvmti();
    if (count_ptr) *count_ptr = 0;
    if (classes_ptr) *classes_ptr = NULL;
    return JVMTI_ERROR_ACCESS_DENIED;
}
static jvmtiError JNICALL fortress_bad_alloc(jvmtiEnv *env, jlong size, unsigned char **mem_ptr) {
    (void)env;
    if (!mem_ptr || size < 0) return JVMTI_ERROR_NULL_POINTER;
    if (size == 0) { *mem_ptr = NULL; return JVMTI_ERROR_NONE; }
    *mem_ptr = (unsigned char *)malloc((size_t)size);
    return *mem_ptr ? JVMTI_ERROR_NONE : JVMTI_ERROR_OUT_OF_MEMORY;
}
static jvmtiError JNICALL fortress_bad_dealloc(jvmtiEnv *env, unsigned char *mem) {
    (void)env;
    if (mem) free(mem);
    return JVMTI_ERROR_NONE;
}
static jvmtiError JNICALL fortress_bad_get_err_name(jvmtiEnv *env, jvmtiError err, char **name_ptr) {
    (void)env; (void)err;
    if (name_ptr) {
        const char *msg = "JVMTI_ERROR_ACCESS_DENIED";
        size_t len = strlen(msg) + 1u;
        char *copy = (char *)malloc(len);
        if (copy) memcpy(copy, msg, len);
        *name_ptr = copy;
    }
    return JVMTI_ERROR_NONE;
}

static void fortress_init_bad_table(void) {
    void **slots = (void **)&g_fortress.bad_vtable;
    for (size_t i = 0; i < FORTRESS_VTABLE_SLOTS; i++) {
        slots[i] = (void *)fortress_bad_generic;
    }
    g_fortress.bad_vtable.Allocate = fortress_bad_alloc;
    g_fortress.bad_vtable.Deallocate = fortress_bad_dealloc;
    g_fortress.bad_vtable.GetPhase = fortress_bad_get_phase;
    g_fortress.bad_vtable.GetVersionNumber = fortress_bad_get_version;
    g_fortress.bad_vtable.GetCapabilities = fortress_bad_get_caps;
    g_fortress.bad_vtable.GetPotentialCapabilities = fortress_bad_get_caps;
    g_fortress.bad_vtable.GetLoadedClasses = fortress_bad_get_loaded;
    g_fortress.bad_vtable.GetClassLoaderClasses = fortress_bad_get_cl_classes;
    g_fortress.bad_vtable.GetErrorName = fortress_bad_get_err_name;

    memset(g_fortress.bad_env_mem, 0, sizeof(g_fortress.bad_env_mem));
    *(void **)(g_fortress.bad_env_mem + 0) = &g_fortress.bad_vtable;
    *(uint32_t *)(g_fortress.bad_env_mem + 8) = FORTRESS_JVMTI_MAGIC;
    *(uint32_t *)(g_fortress.bad_env_mem + 12) = JVMTI_VERSION_1_2;
}

static void fortress_discover_layout(jvmtiEnv *sample_ti, const jvmtiCapabilities *caps) {
    if (!sample_ti || !fortress_mem_readable(sample_ti, 0x200)) return;
    const uint8_t *p = (const uint8_t *)sample_ti;
    g_fortress.env_size = 0x1b0;
    g_fortress.off_magic = 8;
    g_fortress.off_version = 12;
    g_fortress.off_next = 0x10;
    g_fortress.off_is_retransformable = 0x18;
    g_fortress.off_callbacks = 0x28;
    g_fortress.off_event_enable = 0x160;
    g_fortress.off_caps = 0x178;

    for (size_t off = 8; off <= 0x30; off += 4) {
        uint32_t v = 0;
        memcpy(&v, p + off, 4);
        if (v == FORTRESS_JVMTI_MAGIC) {
            g_fortress.off_magic = off;
            g_fortress.off_version = off + 4;
            g_fortress.off_next = off + 8;
            break;
        }
    }

    if (caps) {
        uint64_t cap0 = 0;
        memcpy(&cap0, caps, 8);
        if (cap0 != 0) {
            for (size_t off = 0x100; off < 0x1f0; off += 8) {
                uint64_t val = 0;
                memcpy(&val, p + off, 8);
                if ((val & cap0) == cap0) {
                    g_fortress.off_caps = off;
                    if (off >= 0x18) g_fortress.off_event_enable = off - 0x18;
                    break;
                }
            }
        }
    }
    g_fortress.layout_valid = 1;
}

static int fortress_is_plausible_env(const jvmtiEnv *cand) {
    if (!cand || !fortress_mem_readable(cand, 0x20)) return 0;
    uint32_t magic = *(const uint32_t *)((const uint8_t *)cand + g_fortress.off_magic);
    uint32_t ver = *(const uint32_t *)((const uint8_t *)cand + g_fortress.off_version);
    if (magic != FORTRESS_JVMTI_MAGIC && magic != 0xDEADu && magic != 0xDEFCu) return 0;
    return (ver & 0xFFFF0000u) == 0x30010000u;
}

static jvmtiEnv *volatile *fortress_find_head_via_chain(jvmtiEnv *needle) {
    if (!needle || !g_fortress.data_rva || !g_fortress.data_size) return NULL;
    uintptr_t start = g_fortress.jvm_base + g_fortress.data_rva;
    size_t n = g_fortress.data_size / sizeof(uintptr_t);
    uintptr_t *slots = (uintptr_t *)start;
    if (!fortress_mem_readable(slots, n * sizeof(uintptr_t))) return NULL;
    for (size_t i = 0; i < n; i++) {
        uintptr_t v = slots[i];
        if (!v || v < 0x10000u) continue;
        jvmtiEnv *cur = (jvmtiEnv *)v;
        if (!fortress_is_plausible_env(cur)) continue;
        for (int hop = 0; hop < 128 && cur; hop++) {
            if (cur == needle) {
                return (jvmtiEnv *volatile *)&slots[i];
            }
            if (!fortress_mem_readable((const uint8_t *)cur + g_fortress.off_next, sizeof(void *))) break;
            cur = *(jvmtiEnv *const *)((const uint8_t *)cur + g_fortress.off_next);
        }
    }
    return NULL;
}

static void fortress_watch_prologue(void *target) {
    if (!target || !fortress_mem_readable(target, 16)) return;
    AcquireSRWLockExclusive(&g_fortress.lock);
    for (size_t i = 0; i < g_fortress.watched_count; i++) {
        if (g_fortress.watched[i].target == target) {
            memcpy(g_fortress.watched[i].expected, target, 16);
            ReleaseSRWLockExclusive(&g_fortress.lock);
            return;
        }
    }
    if (g_fortress.watched_count < FORTRESS_MAX_WATCHED_PROLOGUES) {
        fortress_watched_prologue *w = &g_fortress.watched[g_fortress.watched_count++];
        w->target = target;
        memcpy(w->expected, target, 16);
        w->size = 16;
        w->active = 1;
    }
    ReleaseSRWLockExclusive(&g_fortress.lock);
}

static void fortress_repair_prologue_bytes(void *target, const uint8_t *expected, size_t len) {
    if (!target || !expected || !len || !fortress_mem_readable(target, len)) return;
    if (memcmp(target, expected, len) == 0) return;
    DWORD old_prot = 0;
    if (VirtualProtect(target, len, PAGE_EXECUTE_READWRITE, &old_prot)) {
        memcpy(target, expected, len);
        VirtualProtect(target, len, old_prot, &old_prot);
        FlushInstructionCache(GetCurrentProcess(), target, len);
        InterlockedIncrement(&g_fortress.repairs_count);
    }
}

static void fortress_repair_jvm_vtable(void) {
    if (!g_fortress.vtable_valid || !g_fortress.jvm_vtable_mem) return;
    void **clean_slots = (void **)&g_fortress.jvm_clean_vtable;
    void **live_slots = g_fortress.jvm_vtable_mem;
    if (!fortress_mem_readable(live_slots, sizeof(struct jvmtiInterface_1_))) return;
    int mismatch = 0;
    for (size_t i = 0; i < FORTRESS_VTABLE_SLOTS; i++) {
        if (clean_slots[i] && live_slots[i] != clean_slots[i]) {
            mismatch = 1;
            break;
        }
    }
    if (!mismatch) return;
    DWORD old_prot = 0;
    if (VirtualProtect(live_slots, sizeof(struct jvmtiInterface_1_), PAGE_READWRITE, &old_prot)) {
        for (size_t i = 0; i < FORTRESS_VTABLE_SLOTS; i++) {
            if (clean_slots[i] && live_slots[i] != clean_slots[i]) {
                live_slots[i] = clean_slots[i];
            }
        }
        VirtualProtect(live_slots, sizeof(struct jvmtiInterface_1_), old_prot, &old_prot);
        InterlockedIncrement(&g_fortress.vtable_repairs_count);
    }
}

static void fortress_repair_chain_and_env(jvmtiEnv *env, int need_cflh_active) {
    if (!env || !fortress_mem_readable(env, g_fortress.env_size)) return;
    uint8_t *eb = (uint8_t *)env;

    if (*(void **)eb != (void *)g_fortress.jvm_vtable_mem &&
            *(void **)eb != (void *)&g_fortress.private_vtable) {
        if (fortress_mem_writable(eb, sizeof(void *))) {
            void *desired = (env == (jvmtiEnv *)g_fortress.stealth_env_mem)
                ? (void *)&g_fortress.private_vtable
                : (g_fortress.jvm_vtable_mem ? (void *)g_fortress.jvm_vtable_mem : (void *)&g_fortress.private_vtable);
            InterlockedExchangePointer((PVOID volatile *)eb, desired);
            InterlockedIncrement(&g_fortress.repairs_count);
        }
    }

    uint32_t *magic = (uint32_t *)(eb + g_fortress.off_magic);
    if (*magic != FORTRESS_JVMTI_MAGIC && fortress_mem_writable(magic, 4)) {
        *magic = FORTRESS_JVMTI_MAGIC;
        InterlockedIncrement(&g_fortress.repairs_count);
    }
    uint32_t *ver = (uint32_t *)(eb + g_fortress.off_version);
    if (*ver != JVMTI_VERSION_1_2 && fortress_mem_writable(ver, 4)) {
        *ver = JVMTI_VERSION_1_2;
    }
    if (fortress_mem_writable(eb + g_fortress.off_is_retransformable, 1) &&
            eb[g_fortress.off_is_retransformable] == 0) {
        eb[g_fortress.off_is_retransformable] = 1;
    }
    uint64_t cap0 = 0, cap1 = 0;
    memcpy(&cap0, &g_fortress.saved_caps, 8);
    memcpy(&cap1, ((const uint8_t *)&g_fortress.saved_caps) + 8, 8);
    if (fortress_mem_writable(eb + g_fortress.off_caps, 16)) {
        uint64_t *dst0 = (uint64_t *)(eb + g_fortress.off_caps);
        uint64_t *dst1 = (uint64_t *)(eb + g_fortress.off_caps + 8);
        if ((*dst0 & cap0) != cap0 || (*dst1 & cap1) != cap1) {
            *dst0 |= cap0;
            *dst1 |= cap1;
            InterlockedIncrement(&g_fortress.repairs_count);
        }
    }

    if (need_cflh_active) {
        jvmtiEventCallbacks *cb = (jvmtiEventCallbacks *)(eb + g_fortress.off_callbacks);
        void *want_cflh = (g_fortress.get_linkage_env_cb && env == g_fortress.get_linkage_env_cb())
            ? (void *)g_fortress.expected_cflh_linkage
            : (void *)g_fortress.expected_cflh_primary;
        if (fortress_mem_writable(cb, sizeof(*cb))) {
            if (want_cflh && (void *)cb->ClassFileLoadHook != want_cflh) {
                cb->ClassFileLoadHook = (jvmtiEventClassFileLoadHook)want_cflh;
                InterlockedIncrement(&g_fortress.repairs_count);
            }
            if (g_fortress.expected_prepare && (void *)cb->ClassPrepare != (void *)g_fortress.expected_prepare) {
                cb->ClassPrepare = g_fortress.expected_prepare;
                InterlockedIncrement(&g_fortress.repairs_count);
            }
            if (g_fortress.expected_bind && (void *)cb->NativeMethodBind != (void *)g_fortress.expected_bind) {
                cb->NativeMethodBind = g_fortress.expected_bind;
                InterlockedIncrement(&g_fortress.repairs_count);
            }
        }
        if (g_fortress.expected_enable_mask && fortress_mem_writable(eb + g_fortress.off_event_enable, 24)) {
            uint64_t *masks = (uint64_t *)(eb + g_fortress.off_event_enable);
            for (int k = 0; k < 3; k++) {
                if ((masks[k] & g_fortress.expected_enable_mask) != g_fortress.expected_enable_mask) {
                    masks[k] |= g_fortress.expected_enable_mask;
                    InterlockedIncrement(&g_fortress.repairs_count);
                }
            }
        }
    }
}

static int fortress_is_rogue_foreign_env(jvmtiEnv *env, void **out_bad_cb) {
    if (out_bad_cb) *out_bad_cb = NULL;
    if (!env || !g_fortress.is_trusted_code_cb || !fortress_mem_readable(env, g_fortress.env_size)) return 0;
    if (env == g_fortress.primary_ti || env == (jvmtiEnv *)g_fortress.stealth_env_mem) return 0;
    if (g_fortress.is_owned_cb && g_fortress.is_owned_cb(env)) return 0;
    if (g_fortress.get_linkage_env_cb && env == g_fortress.get_linkage_env_cb()) return 0;
    if (g_fortress.get_pending_env_cb && env == g_fortress.get_pending_env_cb()) return 0;

    const uint8_t *eb = (const uint8_t *)env;
    const jvmtiEventCallbacks *cb = (const jvmtiEventCallbacks *)(eb + g_fortress.off_callbacks);
    void *const cbs[] = {
        (void *)cb->ClassFileLoadHook,
        (void *)cb->ClassPrepare,
        (void *)cb->NativeMethodBind,
        (void *)cb->VMInit,
        (void *)cb->ClassLoad,
        (void *)cb->MethodEntry,
        (void *)cb->Exception
    };
    for (size_t i = 0; i < sizeof(cbs) / sizeof(cbs[0]); i++) {
        if (cbs[i] && !g_fortress.is_trusted_code_cb(cbs[i])) {
            if (out_bad_cb) *out_bad_cb = cbs[i];
            return 1;
        }
    }

    void *vt = *(void *const *)eb;
    if (vt && !fortress_in_jvm(vt) && vt != (void *)&g_fortress.private_vtable && vt != (void *)&g_fortress.bad_vtable) {
        if (out_bad_cb) *out_bad_cb = vt;
        return 1;
    }
    return 0;
}

static void fortress_repair_head_chain(jvmtiEnv *required_env) {
    if (!g_fortress.head_env_slot || !fortress_mem_writable((const void *)g_fortress.head_env_slot, sizeof(void *))) {
        return;
    }
    jvmtiEnv *visited[128];
    int vcount = 0;
    int found_required = 0;
    jvmtiEnv *prev = NULL;
    jvmtiEnv *cur = (jvmtiEnv *)InterlockedCompareExchangePointer(
            (PVOID volatile *)g_fortress.head_env_slot, NULL, NULL);

    while (cur && vcount < 128) {
        if (!fortress_is_plausible_env(cur)) {

            if (prev) {
                InterlockedExchangePointer((PVOID volatile *)((uint8_t *)prev + g_fortress.off_next), NULL);
            } else {
                InterlockedExchangePointer((PVOID volatile *)g_fortress.head_env_slot, NULL);
            }
            InterlockedIncrement(&g_fortress.cycles_broken_count);
            break;
        }
        int cycle = 0;
        for (int i = 0; i < vcount; i++) {
            if (visited[i] == cur) { cycle = 1; break; }
        }
        if (cycle) {
            if (prev) {
                InterlockedExchangePointer((PVOID volatile *)((uint8_t *)prev + g_fortress.off_next), NULL);
            }
            InterlockedIncrement(&g_fortress.cycles_broken_count);
            break;
        }
        visited[vcount++] = cur;
        jvmtiEnv *next_env = NULL;
        if (fortress_mem_readable((uint8_t *)cur + g_fortress.off_next, sizeof(void *))) {
            next_env = *(jvmtiEnv *const *)((uint8_t *)cur + g_fortress.off_next);
        }
        void *bad_cb = NULL;
        if (fortress_is_rogue_foreign_env(cur, &bad_cb)) {
            uint8_t *eb = (uint8_t *)cur;
            if (fortress_mem_writable(eb + g_fortress.off_callbacks, sizeof(jvmtiEventCallbacks))) {
                memset(eb + g_fortress.off_callbacks, 0, sizeof(jvmtiEventCallbacks));
            }
            if (fortress_mem_writable(eb + g_fortress.off_event_enable, 24)) {
                memset(eb + g_fortress.off_event_enable, 0, 24);
            }
            if (fortress_mem_writable(eb + g_fortress.off_caps, 16)) {
                memset(eb + g_fortress.off_caps, 0, 16);
            }
            if (prev) {
                InterlockedExchangePointer((PVOID volatile *)((uint8_t *)prev + g_fortress.off_next), next_env);
            } else {
                InterlockedCompareExchangePointer((PVOID volatile *)g_fortress.head_env_slot, next_env, cur);
            }
            if (InterlockedIncrement(&g_fortress.rogue_envs_purged_count) <= 24) {
                fprintf(stderr, "[transcen-fortress] Neutralized untrusted foreign JvmtiEnv env=%p bad_ptr=%p\n",
                        (void *)cur, bad_cb);
                fflush(stderr);
            }
            cur = next_env;
            continue;
        }
        if (cur == required_env) found_required = 1;
        prev = cur;
        cur = next_env;
    }

    if (required_env && !found_required &&
            fortress_mem_writable((uint8_t *)required_env + g_fortress.off_next, sizeof(void *))) {

        for (int attempt = 0; attempt < 8; attempt++) {
            jvmtiEnv *head = (jvmtiEnv *)InterlockedCompareExchangePointer(
                    (PVOID volatile *)g_fortress.head_env_slot, NULL, NULL);
            if (head == required_env) break;

            jvmtiEnv *scan = head;
            int already = 0;
            for (int k = 0; k < 128 && scan; k++) {
                if (scan == required_env) { already = 1; break; }
                if (!fortress_is_plausible_env(scan)) break;
                scan = *(jvmtiEnv *const *)((uint8_t *)scan + g_fortress.off_next);
            }
            if (already) break;
            *(jvmtiEnv **)((uint8_t *)required_env + g_fortress.off_next) = head;
            if (InterlockedCompareExchangePointer((PVOID volatile *)g_fortress.head_env_slot,
                    required_env, head) == head) {
                InterlockedIncrement(&g_fortress.repairs_count);
                break;
            }
        }
    }
}

static void fortress_repair_all(void) {
    if (!g_fortress.layout_valid) return;

    AcquireSRWLockShared(&g_fortress.lock);
    for (size_t i = 0; i < g_fortress.watched_count; i++) {
        if (g_fortress.watched[i].active) {
            fortress_repair_prologue_bytes(g_fortress.watched[i].target,
                    g_fortress.watched[i].expected, g_fortress.watched[i].size);
        }
    }
    ReleaseSRWLockShared(&g_fortress.lock);

    fortress_repair_jvm_vtable();

    jvmtiEnv *linkage = g_fortress.get_linkage_env_cb ? g_fortress.get_linkage_env_cb() : NULL;
    jvmtiEnv *pending = g_fortress.get_pending_env_cb ? g_fortress.get_pending_env_cb() : NULL;
    int primary_retired = (linkage != NULL)
            || (g_fortress.is_primary_cflh_retired_cb && g_fortress.is_primary_cflh_retired_cb());
    jvmtiEnv *active = linkage ? linkage : ((primary_retired && pending) ? pending : g_fortress.primary_ti);
    if (g_fortress.primary_ti) {
        fortress_repair_chain_and_env(g_fortress.primary_ti, !primary_retired);
    }
    if (linkage) {
        fortress_repair_chain_and_env(linkage, 1);
    }
    if (pending && pending != linkage && pending != g_fortress.primary_ti) {
        fortress_repair_chain_and_env(pending, 1);
    }
    if (g_fortress.stealth_valid) {
        fortress_repair_chain_and_env((jvmtiEnv *)g_fortress.stealth_env_mem, 0);
    }
    fortress_repair_head_chain(active);
}

static int fortress_is_cflh_healthy(void) {
    if (!g_fortress.layout_valid) return 1;
    if (InterlockedCompareExchange(&g_fortress.rogue_envs_purged_count, 0, 0) > 0 ||
            InterlockedCompareExchange(&g_fortress.repairs_count, 0, 0) > 0) {
        InterlockedExchange(&g_fortress.native_cflh_compromised, 1);
        return 0;
    }
    if (!g_fortress.head_env_slot) return 0;
    jvmtiEnv *linkage = g_fortress.get_linkage_env_cb ? g_fortress.get_linkage_env_cb() : NULL;
    jvmtiEnv *pending = g_fortress.get_pending_env_cb ? g_fortress.get_pending_env_cb() : NULL;
    int primary_retired = (linkage != NULL)
            || (g_fortress.is_primary_cflh_retired_cb && g_fortress.is_primary_cflh_retired_cb());
    jvmtiEnv *active = linkage ? linkage : ((primary_retired && pending) ? pending : g_fortress.primary_ti);
    if (!active || !fortress_mem_readable(active, g_fortress.env_size)) return 0;

    const uint8_t *eb = (const uint8_t *)active;
    if (*(const uint32_t *)(eb + g_fortress.off_magic) != FORTRESS_JVMTI_MAGIC) return 0;
    const jvmtiEventCallbacks *cb = (const jvmtiEventCallbacks *)(eb + g_fortress.off_callbacks);
    void *want_cflh = (active != g_fortress.primary_ti)
            ? (void *)g_fortress.expected_cflh_linkage
            : (void *)g_fortress.expected_cflh_primary;
    if (want_cflh && (void *)cb->ClassFileLoadHook != want_cflh) return 0;
    if (g_fortress.expected_enable_mask) {
        const uint64_t *masks = (const uint64_t *)(eb + g_fortress.off_event_enable);
        if ((masks[0] & g_fortress.expected_enable_mask) != g_fortress.expected_enable_mask) return 0;
    }

    jvmtiEnv *cur = *g_fortress.head_env_slot;
    for (int hop = 0; hop < 128 && cur; hop++) {
        if (cur == active) return 1;
        if (!fortress_is_plausible_env(cur)) return 0;
        cur = *(jvmtiEnv *const *)((const uint8_t *)cur + g_fortress.off_next);
    }
    return 0;
}

static void fortress_watch_pristine_prologue(void *target) {
    if (!target || !fortress_in_jvm(target) || !fortress_mem_readable(target, 16)) return;
    uint8_t clean[16];
    if (!fortress_read_pristine((uintptr_t)target, clean, sizeof(clean))) return;
    AcquireSRWLockExclusive(&g_fortress.lock);
    for (size_t i = 0; i < g_fortress.watched_count; i++) {
        if (g_fortress.watched[i].target == target) {
            memcpy(g_fortress.watched[i].expected, clean, 16);
            ReleaseSRWLockExclusive(&g_fortress.lock);
            return;
        }
    }
    if (g_fortress.watched_count < FORTRESS_MAX_WATCHED_PROLOGUES) {
        fortress_watched_prologue *w = &g_fortress.watched[g_fortress.watched_count++];
        w->target = target;
        memcpy(w->expected, clean, 16);
        w->size = 16;
        w->active = 1;
    }
    ReleaseSRWLockExclusive(&g_fortress.lock);
}

static void fortress_watch_deep_callees_depth(void *wrapper_fn, int depth, int max_callees) {
    if (!wrapper_fn || !fortress_in_jvm(wrapper_fn) || depth <= 0 || max_callees <= 0) return;
    uint8_t buf[256];
    if (!fortress_read_pristine((uintptr_t)wrapper_fn, buf, sizeof(buf))) return;
    int watched = 0;
    for (size_t pos = 0; pos < sizeof(buf) && watched < max_callees; ) {
        fortress_hde64s hs; memset(&hs, 0, sizeof(hs));
        unsigned int ilen = hde64_disasm(buf + pos, &hs);
        if (!ilen || pos + ilen > sizeof(buf)) break;
        if (hs.opcode == 0xC3 || hs.opcode == 0xCC) break;
        if ((hs.opcode == 0xE8 || hs.opcode == 0xE9) && (hs.flags & FORTRESS_F_IMM32)) {
            uintptr_t callee = (uintptr_t)wrapper_fn + pos + ilen + (intptr_t)(int32_t)hs.imm.imm32;
            if (fortress_in_jvm((void *)callee) && callee != (uintptr_t)wrapper_fn) {
                fortress_watch_pristine_prologue((void *)callee);
                if (depth > 1) {
                    fortress_watch_deep_callees_depth((void *)callee, depth - 1, 3);
                }
                watched++;
            }
        }
        pos += ilen;
    }
}

static void fortress_watch_deep_callees(void *wrapper_fn, int max_callees) {
    fortress_watch_deep_callees_depth(wrapper_fn, 3, max_callees);
}

static void *fortress_find_deep_get_jvmti(void *get_env_fn) {
    if (!get_env_fn || !fortress_in_jvm(get_env_fn)) return NULL;
    uint8_t buf[256];
    if (!fortress_read_pristine((uintptr_t)get_env_fn, buf, sizeof(buf))) return NULL;
    for (size_t pos = 0; pos < 220; ) {
        fortress_hde64s hs; memset(&hs, 0, sizeof(hs));
        unsigned int ilen = hde64_disasm(buf + pos, &hs);
        if (!ilen || pos + ilen > 256) break;

        if (hs.opcode == 0xE9 && (hs.flags & FORTRESS_F_IMM32)) {
            uintptr_t target = (uintptr_t)get_env_fn + pos + ilen + (intptr_t)(int32_t)hs.imm.imm32;
            if (fortress_in_jvm((void *)target) && target != (uintptr_t)get_env_fn) {
                return (void *)target;
            }
        }
        pos += ilen;
    }
    return NULL;
}

static DWORD WINAPI fortress_watchdog_proc(LPVOID arg) {
    (void)arg;
    if (g_fortress.set_watchdog_tid_cb) g_fortress.set_watchdog_tid_cb(GetCurrentThreadId());
    while (!InterlockedCompareExchange(&g_fortress.watchdog_stop, 0, 0)) {
        fortress_repair_all();
        if (g_fortress.patrol_threads_cb) g_fortress.patrol_threads_cb();
        Sleep(15);
    }
    return 0;
}

static jvmtiEnv *fortress_active_env(jvmtiEnv *preferred) {
    if (preferred && fortress_is_plausible_env(preferred)) {
        uint32_t magic = *(const uint32_t *)((const uint8_t *)preferred + g_fortress.off_magic);
        if (magic == FORTRESS_JVMTI_MAGIC && *(const void **)preferred != NULL) {
            return preferred;
        }
    }
    if (g_fortress.primary_ti && fortress_is_plausible_env(g_fortress.primary_ti) &&
            *(const void **)g_fortress.primary_ti != NULL) {
        return g_fortress.primary_ti;
    }
    if (g_fortress.stealth_valid) {
        return (jvmtiEnv *)g_fortress.stealth_env_mem;
    }
    return preferred;
}

static const struct jvmtiInterface_1_ *fortress_api_table(void) {
    if (g_fortress.vtable_valid) return &g_fortress.private_vtable;
    jvmtiEnv *e = fortress_active_env(g_fortress.primary_ti);
    return e ? *e : NULL;
}

static jint fortress_call_clean_get_env(JavaVM *vm, void **penv, jint version) {
    if (!vm || !penv) return JNI_ERR;
    fortress_get_env_fn fn = g_fortress.clean_get_env ? g_fortress.clean_get_env : g_fortress.orig_get_env;
    if (!fn) fn = (*vm)->GetEnv;
    if (!fn) return JNI_ERR;
    if (g_fortress.own_getenv_tls != TLS_OUT_OF_INDEXES) {
        TlsSetValue(g_fortress.own_getenv_tls, (void *)1);
    }
    jint st = fn(vm, penv, version);
    if (g_fortress.own_getenv_tls != TLS_OUT_OF_INDEXES) {
        TlsSetValue(g_fortress.own_getenv_tls, NULL);
    }
    return st;
}

static jvmtiEnv *fortress_clone_stealth_env(void) {
    if (!g_fortress.stealth_valid || !g_fortress.env_size) return NULL;
    uint8_t *copy = (uint8_t *)HeapAlloc(GetProcessHeap(), HEAP_ZERO_MEMORY, g_fortress.env_size);
    if (!copy) return (jvmtiEnv *)g_fortress.stealth_env_mem;
    memcpy(copy, g_fortress.stealth_env_mem, g_fortress.env_size);
    *(void **)copy = &g_fortress.private_vtable;
    *(void **)(copy + g_fortress.off_next) = NULL;
    return (jvmtiEnv *)copy;
}

static jint JNICALL fortress_hooked_get_env(JavaVM *vm, void **penv, jint version) {
    void *ret = __builtin_return_address(0);
    int is_jvmti = ((uint32_t)version & 0xFFFF0000u) == (uint32_t)JVMTI_VERSION_1;
    if (!is_jvmti) {
        return fortress_call_clean_get_env(vm, penv, version);
    }

    if (!InterlockedCompareExchange(&g_fortress.isolation_active, 0, 0) ||
            fortress_is_trusted_caller(ret)) {
        jint st = fortress_call_clean_get_env(vm, penv, version);
        if (st == JNI_OK && penv && *penv) {
            jvmtiEnv *got = (jvmtiEnv *)*penv;
            if (!fortress_is_plausible_env(got) || !*got) {
                fortress_repair_all();
                *penv = (void *)fortress_clone_stealth_env();
            }
            return JNI_OK;
        }

        jvmtiEnv *fb = fortress_clone_stealth_env();
        if (fb && penv) {
            *penv = (void *)fb;
            return JNI_OK;
        }
        return st;
    }

    if (!penv) return JNI_ERR;
    fortress_note_denied_jvmti();
    *penv = (void *)g_fortress.bad_env_mem;
    if (InterlockedIncrement(&g_fortress.getenv_blocked_count) <= 16) {
        HMODULE caller_mod = NULL;
        wchar_t mpath[MAX_PATH] = {0};
        if (GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS |
                GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT, (LPCWSTR)ret, &caller_mod) && caller_mod) {
            GetModuleFileNameW(caller_mod, mpath, MAX_PATH);
        }
        fprintf(stderr, "[transcen-fortress] Foreign JVMTI GetEnv caller isolated ver=0x%08x caller=%p mod=%ls\n",
                (unsigned)version, ret, mpath[0] ? mpath : L"<unknown>");
        fflush(stderr);
    }
    return JNI_OK;
}

static jint JNICALL fortress_hooked_deep_get_jvmti(JavaVM *vm, void **penv, jint version) {
    void *ret = __builtin_return_address(0);
    if (InterlockedCompareExchange(&g_fortress.isolation_active, 0, 0) &&
            !fortress_is_trusted_caller(ret)) {
        fortress_note_denied_jvmti();
        if (penv) *penv = (void *)g_fortress.bad_env_mem;
        if (InterlockedIncrement(&g_fortress.getenv_blocked_count) <= 16) {
            fprintf(stderr, "[transcen-fortress] Deep get_jvmti_interface caller isolated ver=0x%08x caller=%p\n",
                    (unsigned)version, ret);
            fflush(stderr);
        }
        return JNI_OK;
    }
    return g_fortress.orig_deep_get_jvmti(vm, penv, version);
}

static void fortress_log_jvmti_exec_denied(const char *op, jvmtiEnv *env, void *caller) {
    fortress_note_denied_jvmti();
    if (InterlockedIncrement(&g_fortress.jvmti_exec_blocked_count) <= 24) {
        fprintf(stderr, "[transcen-fortress] Untrusted JVMTI %s denied env=%p caller=%p\n",
                op, (void *)env, caller);
        fflush(stderr);
    }
}

static jvmtiError JNICALL fortress_hooked_redefine(jvmtiEnv *env, jint count, const jvmtiClassDefinition *defs) {
    void *ret = __builtin_return_address(0);
    if (!fortress_is_exec_caller_allowed(ret)) {
        fortress_log_jvmti_exec_denied("RedefineClasses", env, ret);
        return JVMTI_ERROR_ACCESS_DENIED;
    }
    return g_fortress.orig_redefine(env, count, defs);
}

static jvmtiError JNICALL fortress_hooked_retransform(jvmtiEnv *env, jint count, const jclass *classes) {
    void *ret = __builtin_return_address(0);
    if (!fortress_is_exec_caller_allowed(ret)) {
        fortress_log_jvmti_exec_denied("RetransformClasses", env, ret);
        return JVMTI_ERROR_ACCESS_DENIED;
    }
    return g_fortress.orig_retransform(env, count, classes);
}

static jvmtiError JNICALL fortress_hooked_add_caps(jvmtiEnv *env, const jvmtiCapabilities *caps) {
    void *ret = __builtin_return_address(0);
    if (!fortress_is_exec_caller_allowed(ret)) {
        fortress_log_jvmti_exec_denied("AddCapabilities", env, ret);
        return JVMTI_ERROR_ACCESS_DENIED;
    }
    return g_fortress.orig_add_caps(env, caps);
}

static jvmtiError JNICALL fortress_hooked_get_bytecodes(jvmtiEnv *env, jmethodID method, jint *count_ptr, unsigned char **bytes_ptr) {
    void *ret = __builtin_return_address(0);
    if (!fortress_is_exec_caller_allowed(ret)) {
        fortress_log_jvmti_exec_denied("GetBytecodes", env, ret);
        if (count_ptr) *count_ptr = 0;
        if (bytes_ptr) *bytes_ptr = NULL;
        return JVMTI_ERROR_ACCESS_DENIED;
    }
    return g_fortress.orig_get_bytecodes(env, method, count_ptr, bytes_ptr);
}

static jvmtiError JNICALL fortress_hooked_get_const_pool(jvmtiEnv *env, jclass klass, jint *cp_count, jint *cp_bytes, unsigned char **cp_ptr) {
    void *ret = __builtin_return_address(0);
    if (!fortress_is_exec_caller_allowed(ret)) {
        fortress_log_jvmti_exec_denied("GetConstantPool", env, ret);
        if (cp_count) *cp_count = 0;
        if (cp_bytes) *cp_bytes = 0;
        if (cp_ptr) *cp_ptr = NULL;
        return JVMTI_ERROR_ACCESS_DENIED;
    }
    return g_fortress.orig_get_const_pool(env, klass, cp_count, cp_bytes, cp_ptr);
}

static jvmtiError fortress_redefine_direct(JNIEnv *env, jclass type,
        const unsigned char *bytes, jint len) {
    (void)env;
    if (!type || !bytes || len <= 0) return JVMTI_ERROR_INVALID_CLASS;

    fortress_repair_all();
    jvmtiEnv *senv = fortress_active_env(g_fortress.primary_ti);
    const struct jvmtiInterface_1_ *api = fortress_api_table();
    if (!senv || !api || !api->RedefineClasses) return JVMTI_ERROR_INTERNAL;

    fortress_repair_chain_and_env(senv, 0);
    jvmtiClassDefinition def;
    def.klass = type;
    def.class_byte_count = len;
    def.class_bytes = bytes;
    jvmtiError err = api->RedefineClasses(senv, 1, &def);
    if (err != JVMTI_ERROR_NONE && g_fortress.stealth_valid &&
            senv != (jvmtiEnv *)g_fortress.stealth_env_mem) {
        jvmtiEnv *st = (jvmtiEnv *)g_fortress.stealth_env_mem;
        fortress_repair_chain_and_env(st, 0);
        err = api->RedefineClasses(st, 1, &def);
    }
    return err;
}

static uint16_t fortress_be16(const unsigned char *p) {
    return (uint16_t)(((uint16_t)p[0] << 8) | p[1]);
}

static uint32_t fortress_be32(const unsigned char *p) {
    return ((uint32_t)p[0] << 24) | ((uint32_t)p[1] << 16) |
           ((uint32_t)p[2] << 8) | (uint32_t)p[3];
}

static int fortress_cp_entry_at(const unsigned char *buf, jsize len,
        uint16_t cp_count, uint16_t target_idx, size_t *out_off, uint8_t *out_tag) {
    if (target_idx == 0 || target_idx >= cp_count || len < 10) return 0;
    size_t pos = 10;
    for (uint16_t idx = 1; idx < cp_count; ) {
        if (pos >= (size_t)len) return 0;
        uint8_t tag = buf[pos];
        if (idx == target_idx) {
            if (out_off) *out_off = pos;
            if (out_tag) *out_tag = tag;
            return 1;
        }
        size_t adv = 0;
        uint16_t slots = 1;
        switch (tag) {
            case 1: {
                if (pos + 3 > (size_t)len) return 0;
                adv = 3u + fortress_be16(buf + pos + 1);
                break;
            }
            case 3: case 4: case 9: case 10: case 11: case 12: case 17: case 18:
                adv = 5u; break;
            case 5: case 6:
                adv = 9u; slots = 2; break;
            case 7: case 8: case 16: case 19: case 20:
                adv = 3u; break;
            case 15:
                adv = 4u; break;
            default:
                return 0;
        }
        if (pos + adv > (size_t)len) return 0;
        pos += adv;
        idx = (uint16_t)(idx + slots);
    }
    return 0;
}

static int fortress_extract_class_name(const unsigned char *buf, jsize len, char *out, size_t cap) {
    if (!buf || len < 16 || !out || cap < 2) return 0;
    if (fortress_be32(buf) != 0xCAFEBABEu) return 0;
    uint16_t cp_count = fortress_be16(buf + 8);
    if (cp_count < 2) return 0;

    size_t pos = 10;
    for (uint16_t idx = 1; idx < cp_count; ) {
        if (pos >= (size_t)len) return 0;
        uint8_t tag = buf[pos];
        size_t adv = 0;
        uint16_t slots = 1;
        switch (tag) {
            case 1:
                if (pos + 3 > (size_t)len) return 0;
                adv = 3u + fortress_be16(buf + pos + 1);
                break;
            case 3: case 4: case 9: case 10: case 11: case 12: case 17: case 18:
                adv = 5u; break;
            case 5: case 6:
                adv = 9u; slots = 2; break;
            case 7: case 8: case 16: case 19: case 20:
                adv = 3u; break;
            case 15:
                adv = 4u; break;
            default:
                return 0;
        }
        if (pos + adv > (size_t)len) return 0;
        pos += adv;
        idx = (uint16_t)(idx + slots);
    }

    if (pos + 4 > (size_t)len) return 0;
    uint16_t this_cls_idx = fortress_be16(buf + pos + 2);
    size_t cls_off = 0;
    uint8_t cls_tag = 0;
    if (!fortress_cp_entry_at(buf, len, cp_count, this_cls_idx, &cls_off, &cls_tag) ||
            cls_tag != 7 || cls_off + 3 > (size_t)len) {
        return 0;
    }
    uint16_t utf_idx = fortress_be16(buf + cls_off + 1);
    size_t utf_off = 0;
    uint8_t utf_tag = 0;
    if (!fortress_cp_entry_at(buf, len, cp_count, utf_idx, &utf_off, &utf_tag) ||
            utf_tag != 1 || utf_off + 3 > (size_t)len) {
        return 0;
    }
    uint16_t slen = fortress_be16(buf + utf_off + 1);
    if (utf_off + 3 + slen > (size_t)len || slen == 0) return 0;
    size_t copy_len = slen < cap - 1 ? slen : cap - 1;
    memcpy(out, buf + utf_off + 3, copy_len);
    out[copy_len] = '\0';
    return 1;
}

static fortress_define_frame *fortress_current_define_frame(void) {
    if (g_fortress.define_frame_tls == TLS_OUT_OF_INDEXES) return NULL;
    return (fortress_define_frame *)TlsGetValue(g_fortress.define_frame_tls);
}

static inline int fortress_mark_hidden_define0(int enter, int prev) {
    if (g_fortress.hidden_define0_tls == TLS_OUT_OF_INDEXES) return 0;
    if (enter) {
        int old = TlsGetValue(g_fortress.hidden_define0_tls) != NULL;
        TlsSetValue(g_fortress.hidden_define0_tls, (void *)1);
        return old;
    }
    TlsSetValue(g_fortress.hidden_define0_tls, prev ? (void *)1 : NULL);
    return 0;
}

static jclass JNICALL fortress_hooked_define_class(
        JNIEnv *env, const char *name, jobject loader,
        const jbyte *buf, jsize len, jobject pd) {
    if (!InterlockedCompareExchange(&g_fortress.isolation_active, 0, 0) ||
            !g_fortress.transform_cb || !buf || len <= 0) {
        return g_fortress.orig_define(env, name, loader, buf, len, pd);
    }

    char parsed_name[512];
    const char *eff_name = name;
    if (!eff_name && fortress_extract_class_name((const unsigned char *)buf, len, parsed_name, sizeof(parsed_name))) {
        eff_name = parsed_name;
    }

    int healthy = fortress_is_cflh_healthy();
    int use_pre = !healthy || InterlockedCompareExchange(&g_fortress.native_cflh_compromised, 0, 0) != 0;

    fortress_define_frame frame;
    frame.prev = fortress_current_define_frame();
    frame.active = 1;
    frame.cflh_delivered = 0;
    frame.cflh_transformed = 0;
    frame.skip_cflh_transform = 0;

    if (use_pre) {
        if (!healthy) fortress_repair_all();
        jint new_len = 0;
        unsigned char *new_buf = NULL;
        int tr = g_fortress.transform_cb(env, g_fortress.primary_ti, NULL, loader, eff_name, pd,
                len, (const unsigned char *)buf, &new_len, &new_buf, 1, 0);
        if (tr < 0) {
            if (new_buf) free(new_buf);
            return NULL;
        }
        frame.skip_cflh_transform = 1;
        TlsSetValue(g_fortress.define_frame_tls, &frame);
        jclass cls = g_fortress.orig_define(env, name, loader,
                new_buf ? (const jbyte *)new_buf : buf,
                new_buf ? (jsize)new_len : len, pd);
        TlsSetValue(g_fortress.define_frame_tls, frame.prev);
        if (new_buf) {
            InterlockedIncrement(&g_fortress.cflh_fallback_count);
            free(new_buf);
        }
        if (cls && g_fortress.prepared_cb && !(*env)->ExceptionCheck(env)) {
            g_fortress.prepared_cb(env, cls);
        }
        return cls;
    }

    TlsSetValue(g_fortress.define_frame_tls, &frame);
    jclass cls = g_fortress.orig_define(env, name, loader, buf, len, pd);
    TlsSetValue(g_fortress.define_frame_tls, frame.prev);

    if (cls && !frame.cflh_delivered && !(*env)->ExceptionCheck(env)) {
        InterlockedExchange(&g_fortress.native_cflh_compromised, 1);
        fortress_repair_all();
        jint new_len = 0;
        unsigned char *new_buf = NULL;
        int tr = g_fortress.transform_cb(env, g_fortress.primary_ti, NULL, loader, eff_name, pd,
                len, (const unsigned char *)buf, &new_len, &new_buf, 1, 0);
        if (tr >= 0 && new_buf && new_len > 0) {
            jvmtiError rerr = fortress_redefine_direct(env, cls, new_buf, new_len);
            if (rerr == JVMTI_ERROR_NONE) {
                InterlockedIncrement(&g_fortress.cflh_fallback_count);
            }
        }
        if (new_buf) free(new_buf);
    }
    if (cls && g_fortress.prepared_cb && !(*env)->ExceptionCheck(env)) {
        g_fortress.prepared_cb(env, cls);
    }
    return cls;
}

static jclass JNICALL fortress_hooked_define_cond(
        JNIEnv *env, const char *name, jobject loader,
        const jbyte *buf, jsize len, jobject pd, const char *source, jboolean verify) {
    if (!InterlockedCompareExchange(&g_fortress.isolation_active, 0, 0) ||
            !g_fortress.transform_cb || !buf || len <= 0) {
        return g_fortress.orig_define_cond(env, name, loader, buf, len, pd, source, verify);
    }

    char parsed_name[512];
    const char *eff_name = name;
    if (!eff_name && fortress_extract_class_name((const unsigned char *)buf, len, parsed_name, sizeof(parsed_name))) {
        eff_name = parsed_name;
    }

    int healthy = fortress_is_cflh_healthy();
    int use_pre = !healthy || InterlockedCompareExchange(&g_fortress.native_cflh_compromised, 0, 0) != 0;

    fortress_define_frame frame;
    frame.prev = fortress_current_define_frame();
    frame.active = 1;
    frame.cflh_delivered = 0;
    frame.cflh_transformed = 0;
    frame.skip_cflh_transform = 0;

    if (use_pre) {
        if (!healthy) fortress_repair_all();
        jint new_len = 0;
        unsigned char *new_buf = NULL;
        int tr = g_fortress.transform_cb(env, g_fortress.primary_ti, NULL, loader, eff_name, pd,
                len, (const unsigned char *)buf, &new_len, &new_buf, 1, 0);
        if (tr < 0) {
            if (new_buf) free(new_buf);
            return NULL;
        }
        frame.skip_cflh_transform = 1;
        TlsSetValue(g_fortress.define_frame_tls, &frame);
        jclass cls = g_fortress.orig_define_cond(env, name, loader,
                new_buf ? (const jbyte *)new_buf : buf,
                new_buf ? (jsize)new_len : len, pd, source, verify);
        TlsSetValue(g_fortress.define_frame_tls, frame.prev);
        if (new_buf) {
            InterlockedIncrement(&g_fortress.cflh_fallback_count);
            free(new_buf);
        }
        if (cls && g_fortress.prepared_cb && !(*env)->ExceptionCheck(env)) {
            g_fortress.prepared_cb(env, cls);
        }
        return cls;
    }

    TlsSetValue(g_fortress.define_frame_tls, &frame);
    jclass cls = g_fortress.orig_define_cond(env, name, loader, buf, len, pd, source, verify);
    TlsSetValue(g_fortress.define_frame_tls, frame.prev);

    if (cls && !frame.cflh_delivered && !(*env)->ExceptionCheck(env)) {
        InterlockedExchange(&g_fortress.native_cflh_compromised, 1);
        fortress_repair_all();
        jint new_len = 0;
        unsigned char *new_buf = NULL;
        int tr = g_fortress.transform_cb(env, g_fortress.primary_ti, NULL, loader, eff_name, pd,
                len, (const unsigned char *)buf, &new_len, &new_buf, 1, 0);
        if (tr >= 0 && new_buf && new_len > 0) {
            jvmtiError rerr = fortress_redefine_direct(env, cls, new_buf, new_len);
            if (rerr == JVMTI_ERROR_NONE) {
                InterlockedIncrement(&g_fortress.cflh_fallback_count);
            }
        }
        if (new_buf) free(new_buf);
    }
    if (cls && g_fortress.prepared_cb && !(*env)->ExceptionCheck(env)) {
        g_fortress.prepared_cb(env, cls);
    }
    return cls;
}

static jclass JNICALL fortress_hooked_define_with_source(
        JNIEnv *env, const char *name, jobject loader,
        const jbyte *buf, jsize len, jobject pd, const char *source) {
    if (!InterlockedCompareExchange(&g_fortress.isolation_active, 0, 0) ||
            !g_fortress.transform_cb || !buf || len <= 0) {
        return g_fortress.orig_define_src(env, name, loader, buf, len, pd, source);
    }

    char parsed_name[512];
    const char *eff_name = name;
    if (!eff_name && fortress_extract_class_name((const unsigned char *)buf, len, parsed_name, sizeof(parsed_name))) {
        eff_name = parsed_name;
    }

    int healthy = fortress_is_cflh_healthy();
    int use_pre = !healthy || InterlockedCompareExchange(&g_fortress.native_cflh_compromised, 0, 0) != 0;

    fortress_define_frame frame;
    frame.prev = fortress_current_define_frame();
    frame.active = 1;
    frame.cflh_delivered = 0;
    frame.cflh_transformed = 0;
    frame.skip_cflh_transform = 0;

    if (use_pre) {
        if (!healthy) fortress_repair_all();
        jint new_len = 0;
        unsigned char *new_buf = NULL;
        int tr = g_fortress.transform_cb(env, g_fortress.primary_ti, NULL, loader, eff_name, pd,
                len, (const unsigned char *)buf, &new_len, &new_buf, 1, 0);
        if (tr < 0) {
            if (new_buf) free(new_buf);
            return NULL;
        }
        frame.skip_cflh_transform = 1;
        TlsSetValue(g_fortress.define_frame_tls, &frame);
        jclass cls = g_fortress.orig_define_src(env, name, loader,
                new_buf ? (const jbyte *)new_buf : buf,
                new_buf ? (jsize)new_len : len, pd, source);
        TlsSetValue(g_fortress.define_frame_tls, frame.prev);
        if (new_buf) {
            InterlockedIncrement(&g_fortress.cflh_fallback_count);
            free(new_buf);
        }
        if (cls && g_fortress.prepared_cb && !(*env)->ExceptionCheck(env)) {
            g_fortress.prepared_cb(env, cls);
        }
        return cls;
    }

    TlsSetValue(g_fortress.define_frame_tls, &frame);
    jclass cls = g_fortress.orig_define_src(env, name, loader, buf, len, pd, source);
    TlsSetValue(g_fortress.define_frame_tls, frame.prev);

    if (cls && !frame.cflh_delivered && !(*env)->ExceptionCheck(env)) {

        InterlockedExchange(&g_fortress.native_cflh_compromised, 1);
        fortress_repair_all();
        jint new_len = 0;
        unsigned char *new_buf = NULL;
        int tr = g_fortress.transform_cb(env, g_fortress.primary_ti, NULL, loader, eff_name, pd,
                len, (const unsigned char *)buf, &new_len, &new_buf, 1, 0);
        if (tr >= 0 && new_buf && new_len > 0) {
            jvmtiError rerr = fortress_redefine_direct(env, cls, new_buf, new_len);
            if (rerr == JVMTI_ERROR_NONE) {
                InterlockedIncrement(&g_fortress.cflh_fallback_count);
            } else {
                fprintf(stderr, "[transcen-fortress] Post-define self-CFLH redefine failed err=%d cls=%s\n",
                        rerr, eff_name ? eff_name : "<null>");
                fflush(stderr);
            }
        }
        if (new_buf) free(new_buf);
    }
    if (cls && g_fortress.prepared_cb && !(*env)->ExceptionCheck(env)) {
        g_fortress.prepared_cb(env, cls);
    }
    return cls;
}

static jclass JNICALL fortress_hooked_lookup_define(
        JNIEnv *env, jclass lookup, const char *name, const jbyte *buf,
        jsize len, jobject pd, jboolean init, jint flags, jobject classData) {
    int inside_define0 = g_fortress.hidden_define0_tls != TLS_OUT_OF_INDEXES &&
            TlsGetValue(g_fortress.hidden_define0_tls) != NULL;
    if (!InterlockedCompareExchange(&g_fortress.isolation_active, 0, 0) ||
            !g_fortress.transform_cb || !buf || len <= 0 ||
            ((flags & 2) && inside_define0)) {
        return g_fortress.orig_lookup_define(env, lookup, name, buf, len, pd, init, flags, classData);
    }

    jobject loader = NULL;
    if (lookup && g_fortress.get_loader_from_class_cb) {
        loader = g_fortress.get_loader_from_class_cb(env, lookup);
    }

    char parsed_name[512];
    const char *eff_name = name;
    if (!eff_name && fortress_extract_class_name((const unsigned char *)buf, len, parsed_name, sizeof(parsed_name))) {
        eff_name = parsed_name;
    }

    int healthy = !(flags & 2) && fortress_is_cflh_healthy();
    int use_pre = !healthy || InterlockedCompareExchange(&g_fortress.native_cflh_compromised, 0, 0) != 0;

    fortress_define_frame frame;
    frame.prev = fortress_current_define_frame();
    frame.active = 1;
    frame.cflh_delivered = 0;
    frame.cflh_transformed = 0;
    frame.skip_cflh_transform = 0;

    if (use_pre) {
        if (!healthy && !(flags & 2)) fortress_repair_all();
        jint new_len = 0;
        unsigned char *new_buf = NULL;
        int tr = g_fortress.transform_cb(env, g_fortress.primary_ti, NULL, loader, eff_name, pd,
                len, (const unsigned char *)buf, &new_len, &new_buf, 1, (flags & 2) ? 1 : 0);
        if (tr < 0) {
            if (new_buf) free(new_buf);
            if (loader) (*env)->DeleteLocalRef(env, loader);
            return NULL;
        }
        frame.skip_cflh_transform = 1;
        TlsSetValue(g_fortress.define_frame_tls, &frame);
        jclass cls = g_fortress.orig_lookup_define(env, lookup, name,
                new_buf ? (const jbyte *)new_buf : buf,
                new_buf ? (jsize)new_len : len, pd, init, flags, classData);
        TlsSetValue(g_fortress.define_frame_tls, frame.prev);
        if (new_buf) {
            InterlockedIncrement(&g_fortress.cflh_fallback_count);
            free(new_buf);
        }
        if (loader) (*env)->DeleteLocalRef(env, loader);
        if (cls && g_fortress.prepared_cb && !(*env)->ExceptionCheck(env)) {
            g_fortress.prepared_cb(env, cls);
        }
        return cls;
    }

    TlsSetValue(g_fortress.define_frame_tls, &frame);
    jclass cls = g_fortress.orig_lookup_define(env, lookup, name, buf, len, pd, init, flags, classData);
    TlsSetValue(g_fortress.define_frame_tls, frame.prev);

    if (cls && !frame.cflh_delivered && !(*env)->ExceptionCheck(env)) {
        InterlockedExchange(&g_fortress.native_cflh_compromised, 1);
        fortress_repair_all();
        jint new_len = 0;
        unsigned char *new_buf = NULL;
        int tr = g_fortress.transform_cb(env, g_fortress.primary_ti, NULL, loader, eff_name, pd,
                len, (const unsigned char *)buf, &new_len, &new_buf, 1, 0);
        if (tr >= 0 && new_buf && new_len > 0) {
            jvmtiError rerr = fortress_redefine_direct(env, cls, new_buf, new_len);
            if (rerr == JVMTI_ERROR_NONE) {
                InterlockedIncrement(&g_fortress.cflh_fallback_count);
            }
        }
        if (new_buf) free(new_buf);
    }
    if (loader) (*env)->DeleteLocalRef(env, loader);
    if (cls && g_fortress.prepared_cb && !(*env)->ExceptionCheck(env)) {
        g_fortress.prepared_cb(env, cls);
    }
    return cls;
}

static jclass JNICALL fortress_hooked_jni_define_class(
        JNIEnv *env, const char *name, jobject loader, const jbyte *buf, jsize len) {
    if (!InterlockedCompareExchange(&g_fortress.isolation_active, 0, 0) ||
            !g_fortress.transform_cb || !buf || len <= 0) {
        return g_fortress.orig_jni_define(env, name, loader, buf, len);
    }

    char parsed_name[512];
    const char *eff_name = name;
    if (!eff_name && fortress_extract_class_name((const unsigned char *)buf, len, parsed_name, sizeof(parsed_name))) {
        eff_name = parsed_name;
    }

    int healthy = fortress_is_cflh_healthy();
    int use_pre = !healthy || InterlockedCompareExchange(&g_fortress.native_cflh_compromised, 0, 0) != 0;

    fortress_define_frame frame;
    frame.prev = fortress_current_define_frame();
    frame.active = 1;
    frame.cflh_delivered = 0;
    frame.cflh_transformed = 0;
    frame.skip_cflh_transform = 0;

    if (use_pre) {
        if (!healthy) fortress_repair_all();
        jint new_len = 0;
        unsigned char *new_buf = NULL;
        int tr = g_fortress.transform_cb(env, g_fortress.primary_ti, NULL, loader, eff_name, NULL,
                len, (const unsigned char *)buf, &new_len, &new_buf, 1, 0);
        if (tr < 0) {
            if (new_buf) free(new_buf);
            return NULL;
        }
        frame.skip_cflh_transform = 1;
        TlsSetValue(g_fortress.define_frame_tls, &frame);
        jclass cls = g_fortress.orig_jni_define(env, name, loader,
                new_buf ? (const jbyte *)new_buf : buf,
                new_buf ? (jsize)new_len : len);
        TlsSetValue(g_fortress.define_frame_tls, frame.prev);
        if (new_buf) {
            InterlockedIncrement(&g_fortress.cflh_fallback_count);
            free(new_buf);
        }
        if (cls && g_fortress.prepared_cb && !(*env)->ExceptionCheck(env)) {
            g_fortress.prepared_cb(env, cls);
        }
        return cls;
    }

    TlsSetValue(g_fortress.define_frame_tls, &frame);
    jclass cls = g_fortress.orig_jni_define(env, name, loader, buf, len);
    TlsSetValue(g_fortress.define_frame_tls, frame.prev);

    if (cls && !frame.cflh_delivered && !(*env)->ExceptionCheck(env)) {
        InterlockedExchange(&g_fortress.native_cflh_compromised, 1);
        fortress_repair_all();
        jint new_len = 0;
        unsigned char *new_buf = NULL;
        int tr = g_fortress.transform_cb(env, g_fortress.primary_ti, NULL, loader, eff_name, NULL,
                len, (const unsigned char *)buf, &new_len, &new_buf, 1, 0);
        if (tr >= 0 && new_buf && new_len > 0) {
            jvmtiError rerr = fortress_redefine_direct(env, cls, new_buf, new_len);
            if (rerr == JVMTI_ERROR_NONE) {
                InterlockedIncrement(&g_fortress.cflh_fallback_count);
            }
        }
        if (new_buf) free(new_buf);
    }
    if (cls && g_fortress.prepared_cb && !(*env)->ExceptionCheck(env)) {
        g_fortress.prepared_cb(env, cls);
    }
    return cls;
}

static int fortress_is_valid_real_env(jvmtiEnv *cand) {
    if (!cand || !fortress_mem_readable(cand, 0x1b0)) return 0;
    void *vt = *(void *const *)cand;
    if (!fortress_in_jvm(vt)) return 0;
    uint32_t magic = *(const uint32_t *)((const uint8_t *)cand + 8);
    uint32_t ver = *(const uint32_t *)((const uint8_t *)cand + 12);
    return magic == FORTRESS_JVMTI_MAGIC && (ver & 0xFFFF0000u) == 0x30010000u;
}

static void fortress_heal_callees_depth(void *fn_addr, int depth, int max_callees) {
    if (!fn_addr || !fortress_in_jvm(fn_addr) || depth <= 0 || max_callees <= 0) return;
    uint8_t buf[384];
    if (!fortress_read_pristine((uintptr_t)fn_addr, buf, sizeof(buf))) return;
    int healed = 0;
    for (size_t pos = 0; pos < sizeof(buf) && healed < max_callees; ) {
        fortress_hde64s hs; memset(&hs, 0, sizeof(hs));
        unsigned int ilen = hde64_disasm(buf + pos, &hs);
        if (!ilen || pos + ilen > sizeof(buf)) break;
        if (hs.opcode == 0xC3 || hs.opcode == 0xCC) break;
        if ((hs.opcode == 0xE8 || hs.opcode == 0xE9) && (hs.flags & FORTRESS_F_IMM32)) {
            uintptr_t callee = (uintptr_t)fn_addr + pos + ilen + (intptr_t)(int32_t)hs.imm.imm32;
            if (fortress_in_jvm((void *)callee) && callee != (uintptr_t)fn_addr) {
                uint8_t clean[16];
                if (fortress_read_pristine(callee, clean, sizeof(clean))) {
                    fortress_repair_prologue_bytes((void *)callee, clean, sizeof(clean));
                    if (depth > 1) fortress_heal_callees_depth((void *)callee, depth - 1, 3);
                    healed++;
                }
            }
        }
        pos += ilen;
    }
}

static void fortress_heal_direct_callees_from_disk(void *fn_addr, int max_callees) {
    fortress_heal_callees_depth(fn_addr, 2, max_callees);
}

static JavaVM *fortress_find_real_main_vm(void) {
    if (!g_fortress.disk_buf || !g_fortress.data_rva || !g_fortress.data_size) return NULL;
    uintptr_t start = g_fortress.jvm_base + g_fortress.data_rva;
    size_t n = g_fortress.data_size / sizeof(uintptr_t);
    uintptr_t *slots = (uintptr_t *)start;
    if (!fortress_mem_readable(slots, n * sizeof(uintptr_t))) return NULL;
    for (size_t i = 0; i < n; i++) {
        uintptr_t vt = slots[i];
        if (!fortress_in_jvm((const void *)vt)) continue;
        struct JNIInvokeInterface_ clean_iface;
        if (!fortress_read_pristine(vt, &clean_iface, sizeof(clean_iface))) continue;
        if (clean_iface.reserved0 == NULL && clean_iface.reserved1 == NULL && clean_iface.reserved2 == NULL
                && fortress_in_jvm((const void *)clean_iface.DestroyJavaVM)
                && fortress_in_jvm((const void *)clean_iface.AttachCurrentThread)
                && fortress_in_jvm((const void *)clean_iface.DetachCurrentThread)
                && fortress_in_jvm((const void *)clean_iface.GetEnv)
                && fortress_in_jvm((const void *)clean_iface.AttachCurrentThreadAsDaemon)
                && (void *)clean_iface.GetEnv != (void *)clean_iface.DestroyJavaVM) {
            return (JavaVM *)&slots[i];
        }
    }
    return NULL;
}

static void *fortress_find_jvmti_vtable_in_disk(void) {
    if (!g_fortress.disk_buf || !g_fortress.num_sections) return NULL;
    const IMAGE_SECTION_HEADER *sec =
        (const IMAGE_SECTION_HEADER *)(g_fortress.disk_buf + g_fortress.section_off);
    for (uint32_t s = 0; s < g_fortress.num_sections; s++) {
        if (memcmp(sec[s].Name, ".data", 5) != 0 && memcmp(sec[s].Name, ".rdata", 6) != 0) continue;
        uint32_t va = sec[s].VirtualAddress;
        uint32_t sz = sec[s].SizeOfRawData;
        if (sz < sizeof(struct jvmtiInterface_1_)) continue;
        for (uint32_t off = 0; off + sizeof(struct jvmtiInterface_1_) <= sz; off += sizeof(void *)) {
            uintptr_t cand_addr = g_fortress.jvm_base + va + off;
            struct jvmtiInterface_1_ tbl;
            if (!fortress_read_pristine(cand_addr, &tbl, sizeof(tbl))) break;
            if (tbl.reserved1 != NULL || tbl.reserved67 != NULL || tbl.reserved105 != NULL) {
                continue;
            }
            if (!fortress_in_jvm((const void *)tbl.SetEventNotificationMode)
                    || !fortress_in_jvm((const void *)tbl.AddCapabilities)
                    || !fortress_in_jvm((const void *)tbl.GetLoadedClasses)
                    || !fortress_in_jvm((const void *)tbl.RedefineClasses)
                    || !fortress_in_jvm((const void *)tbl.RetransformClasses)
                    || !fortress_in_jvm((const void *)tbl.GetPhase)
                    || !fortress_in_jvm((const void *)tbl.Allocate)
                    || !fortress_in_jvm((const void *)tbl.Deallocate)) {
                continue;
            }
            int valid_slots = 0;
            void *const *ptrs = (void *const *)&tbl;
            for (size_t k = 0; k < FORTRESS_VTABLE_SLOTS; k++) {
                if (ptrs[k] && fortress_in_jvm(ptrs[k])) valid_slots++;
            }
            if (valid_slots >= 110) {
                return (void *)cand_addr;
            }
        }
    }
    return NULL;
}

static int fortress_probe_live_env(jvmtiEnv *cand, const struct jvmtiInterface_1_ *api) {
    if (!cand || !api || !api->GetPhase || !api->GetLoadedClasses || !api->Deallocate) return 0;
    jvmtiPhase phase = JVMTI_PHASE_DEAD;
    if (api->GetPhase(cand, &phase) != JVMTI_ERROR_NONE) return 0;
    if (phase != JVMTI_PHASE_LIVE && phase != JVMTI_PHASE_ONLOAD &&
            phase != JVMTI_PHASE_START && phase != JVMTI_PHASE_PRIMORDIAL) {
        return 0;
    }
    jint cls_count = 0;
    jclass *classes = NULL;
    if (api->GetLoadedClasses(cand, &cls_count, &classes) != JVMTI_ERROR_NONE) return 0;
    if (classes) api->Deallocate(cand, (unsigned char *)classes);
    return cls_count > 50;
}

static int fortress_verify_caps_active(jvmtiEnv *env, const struct jvmtiInterface_1_ *api,
        const jvmtiCapabilities *want) {
    if (!env || !api || !want) return 1;
    uint64_t w0 = 0, w1 = 0;
    memcpy(&w0, want, 8);
    memcpy(&w1, ((const uint8_t *)want) + 8, 8);
    if (api->GetCapabilities) {
        jvmtiCapabilities got;
        memset(&got, 0, sizeof(got));
        if (api->GetCapabilities(env, &got) != JVMTI_ERROR_NONE) return 0;
        uint64_t g0 = 0, g1 = 0;
        memcpy(&g0, &got, 8);
        memcpy(&g1, ((const uint8_t *)&got) + 8, 8);
        if ((g0 & w0) != w0 || (g1 & w1) != w1) return 0;
    }
    if (g_fortress.layout_valid && fortress_mem_readable((const uint8_t *)env + g_fortress.off_caps, 16)) {
        const uint64_t *raw = (const uint64_t *)((const uint8_t *)env + g_fortress.off_caps);
        if ((raw[0] & w0) != w0 || (raw[1] & w1) != w1) return 0;
    }
    return 1;
}

static jvmtiEnv *fortress_find_donor_env_in_data(jvmtiEnv *volatile **out_head_slot) {
    if (out_head_slot) *out_head_slot = NULL;
    if (!g_fortress.data_rva || !g_fortress.data_size) return NULL;
    uintptr_t start = g_fortress.jvm_base + g_fortress.data_rva;
    size_t n = g_fortress.data_size / sizeof(uintptr_t);
    uintptr_t *slots = (uintptr_t *)start;
    if (!fortress_mem_readable(slots, n * sizeof(uintptr_t))) return NULL;
    for (size_t i = 0; i < n; i++) {
        uintptr_t v = slots[i];
        if (!v || v < 0x10000u) continue;
        jvmtiEnv *cand = (jvmtiEnv *)v;
        if (fortress_is_valid_real_env(cand)) {
            if (out_head_slot) *out_head_slot = (jvmtiEnv *volatile *)&slots[i];
            return cand;
        }
    }
    return NULL;
}

static int fortress_init_private_vtable_from_env(jvmtiEnv *sample_ti) {
    if (!sample_ti || !fortress_mem_readable(sample_ti, sizeof(void *))) return 0;
    void *live_vtable = *(void *const *)sample_ti;
    if (fortress_in_jvm(live_vtable)) {
        g_fortress.jvm_vtable_mem = (void **)live_vtable;
        if (fortress_read_pristine((uintptr_t)live_vtable,
                &g_fortress.jvm_clean_vtable, sizeof(struct jvmtiInterface_1_))) {
            memcpy(&g_fortress.private_vtable, &g_fortress.jvm_clean_vtable, sizeof(struct jvmtiInterface_1_));
            g_fortress.vtable_valid = 1;
        }
    }
    if (!g_fortress.vtable_valid) {
        memcpy(&g_fortress.jvm_clean_vtable, *sample_ti, sizeof(struct jvmtiInterface_1_));
        memcpy(&g_fortress.private_vtable, *sample_ti, sizeof(struct jvmtiInterface_1_));
        g_fortress.vtable_valid = 1;
    }
    void **priv = (void **)&g_fortress.private_vtable;
    for (size_t i = 0; i < FORTRESS_VTABLE_SLOTS; i++) {
        if (priv[i] && fortress_in_jvm(priv[i])) {
            void *cloned = fortress_clone_fn(priv[i]);
            if (cloned) priv[i] = cloned;
        }
    }
    return 1;
}

static int fortress_acquire_jvmti_resilient(
        JavaVM *vm,
        JNIEnv **out_jni,
        jvmtiEnv **out_ti,
        struct jvmtiInterface_1_ *out_api,
        const jvmtiCapabilities *want_caps) {
    if (!vm || !out_jni || !out_ti || !out_api) return 0;
    *out_jni = NULL;
    *out_ti = NULL;

    int has_disk = fortress_init_disk_jvm();
    JavaVM *eff_vm = vm;
    if (has_disk && (!fortress_mem_readable(eff_vm, sizeof(void *)) || !fortress_in_jvm((const void *)(*eff_vm)))) {
        JavaVM *real_vm = fortress_find_real_main_vm();
        if (real_vm) {
            eff_vm = real_vm;
            fprintf(stderr, "[transcen-fortress] Resolved real HotSpot JavaVM=%p directly from jvm.dll .data\n",
                    (void *)real_vm);
            fflush(stderr);
        }
    }

    void *pristine_get_env = NULL;
    if (has_disk && fortress_mem_readable(eff_vm, sizeof(void *)) && fortress_in_jvm((const void *)(*eff_vm))) {
        fortress_read_pristine((uintptr_t)(*eff_vm) + offsetof(struct JNIInvokeInterface_, GetEnv),
                &pristine_get_env, sizeof(void *));
    }
    if (!pristine_get_env && fortress_mem_readable(eff_vm, sizeof(void *))) {
        pristine_get_env = (void *)(*eff_vm)->GetEnv;
    }
    if (!pristine_get_env) return 0;

    void *deep_get = has_disk ? fortress_find_deep_get_jvmti(pristine_get_env) : NULL;
    void *cloned_deep = (has_disk && deep_get) ? fortress_clone_fn(deep_get) : NULL;
    void *cloned_ge = has_disk ? fortress_clone_fn_redirect(pristine_get_env, deep_get, cloned_deep) : NULL;
    fortress_get_env_fn eff_get_env = cloned_ge
            ? (fortress_get_env_fn)cloned_ge
            : (fortress_get_env_fn)pristine_get_env;
    if (cloned_ge) g_fortress.clean_get_env = (fortress_get_env_fn)cloned_ge;

    JNIEnv *jni = NULL;
    if (eff_get_env(eff_vm, (void **)&jni, JNI_VERSION_1_8) != JNI_OK || !jni) {
        if ((*vm)->GetEnv(vm, (void **)&jni, JNI_VERSION_1_8) != JNI_OK || !jni) return 0;
    }
    *out_jni = jni;

    jvmtiEnv *got_ti = NULL;
    const char *stage = "stage1-cloned-getenv";
    jint st = eff_get_env(eff_vm, (void **)&got_ti, JVMTI_VERSION_1_2);
    if (st == JNI_OK && fortress_is_valid_real_env(got_ti)) {
        fortress_init_private_vtable_from_env(got_ti);
        if (!fortress_probe_live_env(got_ti, &g_fortress.private_vtable)) {
            got_ti = NULL;
        }
    } else {
        got_ti = NULL;
    }

    if (!got_ti && has_disk && deep_get) {
        fortress_heal_direct_callees_from_disk(deep_get, 6);
        stage = "stage2-healed-create";
        st = eff_get_env(eff_vm, (void **)&got_ti, JVMTI_VERSION_1_2);
        if (st == JNI_OK && fortress_is_valid_real_env(got_ti)) {
            fortress_init_private_vtable_from_env(got_ti);
            if (!fortress_probe_live_env(got_ti, &g_fortress.private_vtable)) {
                got_ti = NULL;
            }
        } else {
            got_ti = NULL;
        }
    }

    if (got_ti) {
        fortress_discover_layout(got_ti, NULL);
        jvmtiEnv *volatile *chain_head = fortress_find_head_via_chain(got_ti);
        if (chain_head) {
            g_fortress.head_env_slot = chain_head;
        } else if (has_disk) {
            jvmtiEnv *volatile *donor_head = NULL;
            if (fortress_find_donor_env_in_data(&donor_head) && donor_head) {
                g_fortress.head_env_slot = donor_head;
                fortress_repair_head_chain(got_ti);
            }
        }
    }

    int synthesized = 0;
    if (!got_ti && has_disk) {
        jvmtiEnv *volatile *head_slot = NULL;
        jvmtiEnv *donor = fortress_find_donor_env_in_data(&head_slot);
        void *vtable_ptr = NULL;
        if (donor) {
            fortress_init_private_vtable_from_env(donor);
            if (fortress_probe_live_env(donor, &g_fortress.private_vtable)) {
                vtable_ptr = *(void *const *)donor;
                fortress_discover_layout(donor, NULL);
            } else {
                donor = NULL;
            }
        }
        if (!vtable_ptr) {
            vtable_ptr = fortress_find_jvmti_vtable_in_disk();
            if (vtable_ptr) {
                g_fortress.env_size = 0x1b0;
                g_fortress.off_magic = 8;
                g_fortress.off_version = 12;
                g_fortress.off_next = 0x10;
                g_fortress.off_is_retransformable = 0x18;
                g_fortress.off_callbacks = 0x28;
                g_fortress.off_event_enable = 0x160;
                g_fortress.off_caps = 0x178;
                g_fortress.layout_valid = 1;
            }
        }
        if (vtable_ptr) {
            size_t esz = g_fortress.env_size ? g_fortress.env_size : 0x1b0;
            uint8_t *synth = (uint8_t *)HeapAlloc(GetProcessHeap(), HEAP_ZERO_MEMORY, esz);
            if (synth) {
                if (donor) memcpy(synth, donor, esz);
                *(void **)(synth + 0) = vtable_ptr;
                *(uint32_t *)(synth + g_fortress.off_magic) = FORTRESS_JVMTI_MAGIC;
                *(uint32_t *)(synth + g_fortress.off_version) = JVMTI_VERSION_1_2;
                *(void **)(synth + g_fortress.off_next) = NULL;
                synth[g_fortress.off_is_retransformable] = 1;
                memset(synth + g_fortress.off_callbacks, 0, sizeof(jvmtiEventCallbacks));
                memset(synth + g_fortress.off_event_enable, 0, 24);
                memset(synth + g_fortress.off_caps, 0, 16);
                if (want_caps) memcpy(synth + g_fortress.off_caps, want_caps, sizeof(*want_caps));
                fortress_init_private_vtable_from_env((jvmtiEnv *)synth);
                if (fortress_probe_live_env((jvmtiEnv *)synth, &g_fortress.private_vtable)) {
                    if (head_slot && fortress_mem_writable((const void *)head_slot, sizeof(void *))) {
                        g_fortress.head_env_slot = head_slot;
                        for (int attempt = 0; attempt < 8; attempt++) {
                            jvmtiEnv *head = (jvmtiEnv *)InterlockedCompareExchangePointer(
                                    (PVOID volatile *)head_slot, NULL, NULL);
                            *(jvmtiEnv **)(synth + g_fortress.off_next) = head;
                            if (InterlockedCompareExchangePointer((PVOID volatile *)head_slot,
                                    (jvmtiEnv *)synth, head) == head) {
                                break;
                            }
                        }
                    }
                    got_ti = (jvmtiEnv *)synth;
                    synthesized = 1;
                    stage = donor ? "stage4-synthesized-donor" : "stage4-synthesized-disk-vtable";
                } else {
                    HeapFree(GetProcessHeap(), 0, synth);
                }
            }
        }
    }

    if (!got_ti) return 0;

    fortress_init_private_vtable_from_env(got_ti);
    fortress_discover_layout(got_ti, NULL);
    memcpy(out_api, &g_fortress.private_vtable, sizeof(*out_api));

    if (want_caps && !synthesized) {
        jvmtiError cerr = out_api->AddCapabilities(got_ti, want_caps);
        if (cerr != JVMTI_ERROR_NONE || !fortress_verify_caps_active(got_ti, out_api, want_caps)) {
            if (has_disk && g_fortress.jvm_clean_vtable.AddCapabilities) {
                fortress_heal_direct_callees_from_disk((void *)g_fortress.jvm_clean_vtable.AddCapabilities, 4);
                cerr = out_api->AddCapabilities(got_ti, want_caps);
            }
            if (cerr != JVMTI_ERROR_NONE || !fortress_verify_caps_active(got_ti, out_api, want_caps)) {
                uint8_t *eb = (uint8_t *)got_ti;
                if (fortress_mem_writable(eb + g_fortress.off_caps, 16)) {
                    uint64_t c0 = 0, c1 = 0;
                    memcpy(&c0, want_caps, 8);
                    memcpy(&c1, ((const uint8_t *)want_caps) + 8, 8);
                    *(uint64_t *)(eb + g_fortress.off_caps) |= c0;
                    *(uint64_t *)(eb + g_fortress.off_caps + 8) |= c1;
                    eb[g_fortress.off_is_retransformable] = 1;
                    fprintf(stderr, "[transcen-fortress] AddCapabilities err=%d or silent no-op detected; capability bits enforced directly\n", cerr);
                    fflush(stderr);
                }
            }
        }
    }

    *out_ti = got_ti;
    fprintf(stderr, "[transcen-fortress] Resilient JVMTI acquired & live-probed via %s ti=%p headSlot=%p clonedGetEnv=%d clonedDeep=%d\n",
            stage, (void *)got_ti, (void *)g_fortress.head_env_slot, cloned_ge ? 1 : 0, cloned_deep ? 1 : 0);
    fflush(stderr);
    return 1;
}

static int fortress_early_init(JavaVM *vm, jvmtiEnv *initial_ti, const jvmtiCapabilities *caps) {
    if (!vm || !initial_ti) return 0;
    g_fortress.vm = vm;
    g_fortress.primary_ti = initial_ti;
    if (g_fortress.own_getenv_tls == TLS_OUT_OF_INDEXES) g_fortress.own_getenv_tls = TlsAlloc();
    if (g_fortress.define_frame_tls == TLS_OUT_OF_INDEXES) g_fortress.define_frame_tls = TlsAlloc();
    if (g_fortress.hidden_define0_tls == TLS_OUT_OF_INDEXES) g_fortress.hidden_define0_tls = TlsAlloc();
    if (g_fortress.denied_getenv_tls == TLS_OUT_OF_INDEXES) g_fortress.denied_getenv_tls = TlsAlloc();
    if (g_fortress.own_getenv_tls == TLS_OUT_OF_INDEXES ||
            g_fortress.define_frame_tls == TLS_OUT_OF_INDEXES ||
            g_fortress.hidden_define0_tls == TLS_OUT_OF_INDEXES ||
            g_fortress.denied_getenv_tls == TLS_OUT_OF_INDEXES) {
        return 0;
    }

    HMODULE self_mod = NULL;
    if (GetModuleHandleExW(GET_MODULE_HANDLE_EX_FLAG_FROM_ADDRESS |
            GET_MODULE_HANDLE_EX_FLAG_UNCHANGED_REFCOUNT,
            (LPCWSTR)(uintptr_t)&fortress_early_init, &self_mod) && self_mod &&
            fortress_mem_readable(self_mod, sizeof(IMAGE_DOS_HEADER))) {
        const IMAGE_DOS_HEADER *sdos = (const IMAGE_DOS_HEADER *)self_mod;
        const IMAGE_NT_HEADERS64 *snt = (const IMAGE_NT_HEADERS64 *)((const uint8_t *)self_mod + sdos->e_lfanew);
        if (sdos->e_magic == IMAGE_DOS_SIGNATURE && fortress_mem_readable(snt, sizeof(*snt)) &&
                snt->Signature == IMAGE_NT_SIGNATURE) {
            g_fortress.own_base = (uintptr_t)self_mod;
            g_fortress.own_size = snt->OptionalHeader.SizeOfImage;
        }
    }

    fortress_init_bad_table();
    fortress_discover_layout(initial_ti, caps);
    if (caps) g_fortress.saved_caps = *caps;

    if (!fortress_init_disk_jvm()) {

        memcpy(&g_fortress.jvm_clean_vtable, *initial_ti, sizeof(struct jvmtiInterface_1_));
        memcpy(&g_fortress.private_vtable, *initial_ti, sizeof(struct jvmtiInterface_1_));
        g_fortress.jvm_vtable_mem = (void **)*initial_ti;
        g_fortress.vtable_valid = 1;
    } else {
        void *live_vtable = (void *)*initial_ti;
        g_fortress.jvm_vtable_mem = fortress_in_jvm(live_vtable) ? (void **)live_vtable : g_fortress.jvm_vtable_mem;
        if (!g_fortress.vtable_valid) {
            if (g_fortress.jvm_vtable_mem &&
                    fortress_read_pristine((uintptr_t)g_fortress.jvm_vtable_mem,
                            &g_fortress.jvm_clean_vtable, sizeof(struct jvmtiInterface_1_))) {
                memcpy(&g_fortress.private_vtable, &g_fortress.jvm_clean_vtable, sizeof(struct jvmtiInterface_1_));
                g_fortress.vtable_valid = 1;
            } else {
                memcpy(&g_fortress.jvm_clean_vtable, *initial_ti, sizeof(struct jvmtiInterface_1_));
                memcpy(&g_fortress.private_vtable, *initial_ti, sizeof(struct jvmtiInterface_1_));
                g_fortress.vtable_valid = 1;
            }

            void **priv = (void **)&g_fortress.private_vtable;
            for (size_t i = 0; i < FORTRESS_VTABLE_SLOTS; i++) {
                if (priv[i] && fortress_in_jvm(priv[i])) {
                    void *cloned = fortress_clone_fn(priv[i]);
                    if (cloned) priv[i] = cloned;
                }
            }
        }

        if (!g_fortress.clean_get_env) {
            void *raw_get_env = NULL;
            if (fortress_in_jvm((const void *)(*vm))) {
                fortress_read_pristine((uintptr_t)(*vm) + offsetof(struct JNIInvokeInterface_, GetEnv),
                        &raw_get_env, sizeof(void *));
            }
            if (!raw_get_env) raw_get_env = (void *)(*vm)->GetEnv;
            if (raw_get_env) {
                void *deep_get = fortress_find_deep_get_jvmti(raw_get_env);
                void *cloned_deep = deep_get ? fortress_clone_fn(deep_get) : NULL;
                void *cloned_ge = fortress_clone_fn_redirect(raw_get_env, deep_get, cloned_deep);
                if (cloned_ge) {
                    g_fortress.clean_get_env = (fortress_get_env_fn)cloned_ge;
                }
            }
        }

        g_fortress.head_env_slot = fortress_find_head_via_chain(initial_ti);
    }

    if (!g_fortress.head_env_slot) {
        g_fortress.head_env_slot = fortress_find_head_via_chain(initial_ti);
    }

    if (g_fortress.env_size <= FORTRESS_ENV_MAX_SIZE &&
            fortress_mem_readable(initial_ti, g_fortress.env_size)) {
        memcpy(g_fortress.stealth_env_mem, initial_ti, g_fortress.env_size);
        *(void **)(g_fortress.stealth_env_mem + 0) = &g_fortress.private_vtable;
        *(void **)(g_fortress.stealth_env_mem + g_fortress.off_next) = NULL;
        memset(g_fortress.stealth_env_mem + g_fortress.off_callbacks, 0, sizeof(jvmtiEventCallbacks));
        memset(g_fortress.stealth_env_mem + g_fortress.off_event_enable, 0, 24);
        g_fortress.stealth_valid = 1;
    }

    return 1;
}

static void fortress_capture_event_enable_mask(jvmtiEnv *ti_armed) {
    if (!ti_armed || !g_fortress.layout_valid || !fortress_mem_readable(ti_armed, g_fortress.env_size)) return;
    const uint64_t *masks = (const uint64_t *)((const uint8_t *)ti_armed + g_fortress.off_event_enable);
    g_fortress.expected_enable_mask |= masks[0];
}

static void fortress_seal_slab_ro(void) {
    if (g_fortress.exec_slab) {
        DWORD old_prot = 0;
        VirtualProtect(g_fortress.exec_slab, g_fortress.slab_cap, PAGE_EXECUTE_READ, &old_prot);
    }
}

static int fortress_install_runtime_hooks(
        JNIEnv *env,
        fortress_transform_cb transform_cb,
        fortress_prepared_cb prepared_cb,
        jobject (*get_loader_cb)(JNIEnv *, jclass),
        jvmtiEnv *(*get_linkage_env_cb)(void),
        jvmtiEnv *(*get_pending_env_cb)(void),
        int (*is_primary_cflh_retired_cb)(void),
        fortress_env_owned_cb is_owned_cb,
        void (JNICALL *cflh_primary)(jvmtiEnv *, JNIEnv *, jclass, jobject, const char *,
                jobject, jint, const unsigned char *, jint *, unsigned char **),
        void (JNICALL *cflh_linkage)(jvmtiEnv *, JNIEnv *, jclass, jobject, const char *,
                jobject, jint, const unsigned char *, jint *, unsigned char **),
        void (JNICALL *prepare_cb)(jvmtiEnv *, JNIEnv *, jthread, jclass),
        void (JNICALL *bind_cb)(jvmtiEnv *, JNIEnv *, jthread, jmethodID, void *, void **),
        int (*is_trusted_code_cb)(void *),
        void (*patrol_threads_cb)(void),
        void (*set_watchdog_tid_cb)(DWORD),
        const char **out_stage) {
    g_fortress.transform_cb = transform_cb;
    g_fortress.prepared_cb = prepared_cb;
    g_fortress.get_loader_from_class_cb = get_loader_cb;
    g_fortress.get_linkage_env_cb = get_linkage_env_cb;
    g_fortress.get_pending_env_cb = get_pending_env_cb;
    g_fortress.is_primary_cflh_retired_cb = is_primary_cflh_retired_cb;
    g_fortress.is_owned_cb = is_owned_cb;
    g_fortress.expected_cflh_primary = cflh_primary;
    g_fortress.expected_cflh_linkage = cflh_linkage;
    g_fortress.expected_prepare = prepare_cb;
    g_fortress.expected_bind = bind_cb;
    g_fortress.is_trusted_code_cb = is_trusted_code_cb;
    g_fortress.patrol_threads_cb = patrol_threads_cb;
    g_fortress.set_watchdog_tid_cb = set_watchdog_tid_cb;

    fortress_capture_event_enable_mask(g_fortress.primary_ti);
    fortress_seal_slab_ro();

    HMODULE jvm = GetModuleHandleW(L"jvm.dll");
    void *def_plain = jvm ? (void *)GetProcAddress(jvm, "JVM_DefineClass") : NULL;
    void *def_src = jvm ? (void *)GetProcAddress(jvm, "JVM_DefineClassWithSource") : NULL;
    void *def_cond = jvm ? (void *)GetProcAddress(jvm, "JVM_DefineClassWithSourceCond") : NULL;
    void *def_lookup = jvm ? (void *)GetProcAddress(jvm, "JVM_LookupDefineClass") : NULL;
    void *get_env = g_fortress.vm ? (void *)(*g_fortress.vm)->GetEnv : NULL;

    MH_STATUS st = MH_OK;
    if (def_plain) {
        st = MH_CreateHook(def_plain, (void *)fortress_hooked_define_class,
                (void **)&g_fortress.orig_define);
        if (st == MH_OK || st == MH_ERROR_ALREADY_CREATED) st = MH_EnableHook(def_plain);
        if (st == MH_OK) {
            g_fortress.target_define = def_plain;
            fortress_watch_prologue(def_plain);
        }
    }
    if (def_cond) {
        st = MH_CreateHook(def_cond, (void *)fortress_hooked_define_cond,
                (void **)&g_fortress.orig_define_cond);
        if (st == MH_OK || st == MH_ERROR_ALREADY_CREATED) st = MH_EnableHook(def_cond);
        if (st == MH_OK) {
            g_fortress.target_define_cond = def_cond;
            fortress_watch_prologue(def_cond);
        }
    }
    if (def_src) {
        st = MH_CreateHook(def_src, (void *)fortress_hooked_define_with_source,
                (void **)&g_fortress.orig_define_src);
        if (st == MH_OK || st == MH_ERROR_ALREADY_CREATED) st = MH_EnableHook(def_src);
        if (st != MH_OK) { if (out_stage) *out_stage = "JVM_DefineClassWithSource"; return 0; }
        g_fortress.target_define_src = def_src;
        fortress_watch_prologue(def_src);
    }
    if (def_lookup) {
        st = MH_CreateHook(def_lookup, (void *)fortress_hooked_lookup_define,
                (void **)&g_fortress.orig_lookup_define);
        if (st == MH_OK || st == MH_ERROR_ALREADY_CREATED) st = MH_EnableHook(def_lookup);
        if (st != MH_OK) { if (out_stage) *out_stage = "JVM_LookupDefineClass"; return 0; }
        g_fortress.target_lookup_define = def_lookup;
        fortress_watch_prologue(def_lookup);
    }
    void *jni_define = env && *env ? (void *)(*env)->DefineClass : NULL;
    if (jni_define) {
        st = MH_CreateHook(jni_define, (void *)fortress_hooked_jni_define_class,
                (void **)&g_fortress.orig_jni_define);
        if (st == MH_OK || st == MH_ERROR_ALREADY_CREATED) st = MH_EnableHook(jni_define);
        if (st == MH_OK) {
            g_fortress.target_jni_define = jni_define;
            fortress_watch_prologue(jni_define);
        }
    }
    if (get_env) {
        st = MH_CreateHook(get_env, (void *)fortress_hooked_get_env,
                (void **)&g_fortress.orig_get_env);
        if (st == MH_OK || st == MH_ERROR_ALREADY_CREATED) st = MH_EnableHook(get_env);
        if (st != MH_OK) { if (out_stage) *out_stage = "JavaVM::GetEnv"; return 0; }
        g_fortress.target_get_env = get_env;
        fortress_watch_prologue(get_env);

        void *deep_get = fortress_find_deep_get_jvmti(get_env);
        if (deep_get) {
            MH_STATUS dst = MH_CreateHook(deep_get, (void *)fortress_hooked_deep_get_jvmti,
                    (void **)&g_fortress.orig_deep_get_jvmti);
            if (dst == MH_OK || dst == MH_ERROR_ALREADY_CREATED) dst = MH_EnableHook(deep_get);
            if (dst == MH_OK) {
                g_fortress.target_deep_get_jvmti = deep_get;
                fortress_watch_prologue(deep_get);
            }
        }
    }

    int exec_hooks_ok = 0;
    if (g_fortress.vtable_valid) {
        struct { void *target; void *detour; void **orig; } jexec[] = {
            { (void *)g_fortress.jvm_clean_vtable.RedefineClasses,    (void *)fortress_hooked_redefine,       (void **)&g_fortress.orig_redefine },
            { (void *)g_fortress.jvm_clean_vtable.RetransformClasses, (void *)fortress_hooked_retransform,    (void **)&g_fortress.orig_retransform },
            { (void *)g_fortress.jvm_clean_vtable.AddCapabilities,    (void *)fortress_hooked_add_caps,       (void **)&g_fortress.orig_add_caps },
            { (void *)g_fortress.jvm_clean_vtable.GetBytecodes,       (void *)fortress_hooked_get_bytecodes,  (void **)&g_fortress.orig_get_bytecodes },
            { (void *)g_fortress.jvm_clean_vtable.GetConstantPool,    (void *)fortress_hooked_get_const_pool, (void **)&g_fortress.orig_get_const_pool }
        };
        for (size_t i = 0; i < sizeof(jexec) / sizeof(jexec[0]); i++) {
            if (!jexec[i].target || !fortress_in_jvm(jexec[i].target)) continue;
            fortress_watch_deep_callees(jexec[i].target, 4);
            MH_STATUS est = MH_CreateHook(jexec[i].target, jexec[i].detour, jexec[i].orig);
            if (est == MH_OK) {
                if (MH_EnableHook(jexec[i].target) == MH_OK) {
                    fortress_watch_prologue(jexec[i].target);
                    exec_hooks_ok++;
                } else {
                    MH_RemoveHook(jexec[i].target);
                }
            }
        }
    }

    InterlockedExchange(&g_fortress.isolation_active, 1);

    if (InterlockedCompareExchange(&g_fortress.watchdog_running, 1, 0) == 0) {
        g_fortress.watchdog_thread = CreateThread(NULL, 0, fortress_watchdog_proc, NULL, 0, NULL);
        if (!g_fortress.watchdog_thread) {
            InterlockedExchange(&g_fortress.watchdog_running, 0);
        }
    }

    fprintf(stderr, "[transcen-fortress] JVMTI fortress ready headSlot=%p envSize=0x%zx stealth=%d deepGet=%d execGuards=%d watched=%zu slabUsed=%zu/%zu\n",
            (void *)g_fortress.head_env_slot, g_fortress.env_size,
            g_fortress.stealth_valid, g_fortress.target_deep_get_jvmti ? 1 : 0,
            exec_hooks_ok, g_fortress.watched_count, g_fortress.slab_used, g_fortress.slab_cap);
    fflush(stderr);
    return 1;
}

static inline void fortress_shutdown(void) {
    if (InterlockedCompareExchange(&g_fortress.watchdog_running, 0, 1) == 1) {
        InterlockedExchange(&g_fortress.watchdog_stop, 1);
        if (g_fortress.watchdog_thread) {
            WaitForSingleObject(g_fortress.watchdog_thread, 1000);
            CloseHandle(g_fortress.watchdog_thread);
            g_fortress.watchdog_thread = NULL;
        }
    }
}

#endif

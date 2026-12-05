#ifndef TRANSCEN_NIRVANA_H
#define TRANSCEN_NIRVANA_H

#include <windows.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

typedef struct {
    ULONG Version;
    ULONG Reserved;
    PVOID Callback;
} transcen_process_instr_cb_info;

typedef struct {
    uintptr_t base;
    size_t size;
} transcen_nirvana_range;

__attribute__((used)) volatile uintptr_t nirvana_ntdll_base;
__attribute__((used)) volatile size_t    nirvana_ntdll_size;
__attribute__((used)) volatile uintptr_t nirvana_win32u_base;
__attribute__((used)) volatile size_t    nirvana_win32u_size;
__attribute__((used)) volatile uintptr_t nirvana_kbase_base;
__attribute__((used)) volatile size_t    nirvana_kbase_size;
__attribute__((used)) volatile uintptr_t nirvana_k32_base;
__attribute__((used)) volatile size_t    nirvana_k32_size;
__attribute__((used)) volatile uintptr_t nirvana_jvm_base;
__attribute__((used)) volatile size_t    nirvana_jvm_size;
__attribute__((used)) volatile uintptr_t nirvana_own_base;
__attribute__((used)) volatile size_t    nirvana_own_size;
__attribute__((used)) volatile uint32_t  nirvana_tls_byte_offset;
static volatile LONG      nirvana_active;
static volatile LONG      nirvana_blocks;
static DWORD              nirvana_install_tls = TLS_OUT_OF_INDEXES;

#define NIRVANA_MAX_CACHED_RANGES 256
static transcen_nirvana_range nirvana_cached_ranges[NIRVANA_MAX_CACHED_RANGES];
static volatile LONG          nirvana_cached_count;

static int (*nirvana_trusted_code_fn)(void *);
static void (*nirvana_note_denial_fn)(void);
static NTSTATUS (NTAPI *nirvana_set_info_proc_raw)(HANDLE, ULONG, PVOID, ULONG);

static int nirvana_get_module_span(HMODULE mod, uintptr_t *out_base, size_t *out_size) {
    if (!mod || !out_base || !out_size) return 0;
    const IMAGE_DOS_HEADER *dos = (const IMAGE_DOS_HEADER *)mod;
    if (dos->e_magic != IMAGE_DOS_SIGNATURE || dos->e_lfanew < 0 || dos->e_lfanew > 0x100000) return 0;
    const IMAGE_NT_HEADERS64 *nt = (const IMAGE_NT_HEADERS64 *)((const uint8_t *)mod + dos->e_lfanew);
    if (nt->Signature != IMAGE_NT_SIGNATURE || nt->OptionalHeader.Magic != IMAGE_NT_OPTIONAL_HDR64_MAGIC) return 0;
    *out_base = (uintptr_t)mod;
    *out_size = (size_t)nt->OptionalHeader.SizeOfImage;
    return 1;
}

static int nirvana_image_export_name_eq_ci(void *alloc_base, const char *expected) {
    uintptr_t b = 0; size_t s = 0;
    if (!nirvana_get_module_span((HMODULE)alloc_base, &b, &s)) return 0;
    const uint8_t *base = (const uint8_t *)b;
    const IMAGE_DOS_HEADER *dos = (const IMAGE_DOS_HEADER *)base;
    const IMAGE_NT_HEADERS64 *nt = (const IMAGE_NT_HEADERS64 *)(base + dos->e_lfanew);
    IMAGE_DATA_DIRECTORY dir = nt->OptionalHeader.DataDirectory[IMAGE_DIRECTORY_ENTRY_EXPORT];
    if (!dir.VirtualAddress || dir.VirtualAddress + sizeof(IMAGE_EXPORT_DIRECTORY) > s) return 0;
    const IMAGE_EXPORT_DIRECTORY *exp = (const IMAGE_EXPORT_DIRECTORY *)(base + dir.VirtualAddress);
    if (!exp->Name || exp->Name >= s) return 0;
    const char *name = (const char *)(base + exp->Name);
    size_t max_len = s - exp->Name;
    size_t i = 0;
    for (; expected[i] && i < max_len; i++) {
        char a = name[i];
        char e = expected[i];
        if (a >= 'A' && a <= 'Z') a = (char)(a - 'A' + 'a');
        if (e >= 'A' && e <= 'Z') e = (char)(e - 'A' + 'a');
        if (a != e) return 0;
    }
    return expected[i] == '\0' && i < max_len && name[i] == '\0';
}

static int nirvana_in_cached_range(uintptr_t addr) {
    LONG n = InterlockedCompareExchange(&nirvana_cached_count, 0, 0);
    if (n > NIRVANA_MAX_CACHED_RANGES) n = NIRVANA_MAX_CACHED_RANGES;
    for (LONG i = 0; i < n; i++) {
        uintptr_t b = nirvana_cached_ranges[i].base;
        size_t s = nirvana_cached_ranges[i].size;
        if (b && s && addr >= b && (addr - b) < s) return 1;
    }
    return 0;
}

static void nirvana_cache_image_range(void *alloc_base) {
    uintptr_t b = 0;
    size_t s = 0;
    if (!nirvana_get_module_span((HMODULE)alloc_base, &b, &s)) return;
    if (nirvana_in_cached_range(b)) return;
    for (;;) {
        LONG cur = InterlockedCompareExchange(&nirvana_cached_count, 0, 0);
        if (cur >= NIRVANA_MAX_CACHED_RANGES) return;
        for (LONG i = 0; i < cur; i++) {
            if (nirvana_cached_ranges[i].base == b) return;
        }
        if (InterlockedCompareExchange(&nirvana_cached_count, cur + 1, cur) == cur) {
            nirvana_cached_ranges[cur].size = s;
            MemoryBarrier();
            nirvana_cached_ranges[cur].base = b;
            return;
        }
    }
}

uint64_t nirvana_verify_syscall(void *r10_rip, void *ret_addr, uint64_t rax_status) {
    if (!InterlockedCompareExchange(&nirvana_active, 0, 0)) return rax_status;

    uintptr_t rip = (uintptr_t)r10_rip;
    uintptr_t nbase = nirvana_ntdll_base;
    size_t    nsize = nirvana_ntdll_size;
    int in_ntdll = (nbase && rip >= nbase && (rip - nbase) < nsize);

    if (!in_ntdll) {
        uintptr_t wb = nirvana_win32u_base;
        size_t    ws = nirvana_win32u_size;
        if (wb && rip >= wb && (rip - wb) < ws) {
            return rax_status;
        }

        MEMORY_BASIC_INFORMATION rip_mbi;
        if (!wb && VirtualQuery(r10_rip, &rip_mbi, sizeof(rip_mbi)) && rip_mbi.Type == MEM_IMAGE
                && nirvana_image_export_name_eq_ci(rip_mbi.AllocationBase, "win32u.dll")) {
            uintptr_t b = 0; size_t sz = 0;
            if (nirvana_get_module_span((HMODULE)rip_mbi.AllocationBase, &b, &sz)) {
                nirvana_win32u_size = sz;
                MemoryBarrier();
                nirvana_win32u_base = b;
                return rax_status;
            }
        }

        if (nirvana_note_denial_fn) nirvana_note_denial_fn();
        if (InterlockedIncrement(&nirvana_blocks) <= 32) {
            fprintf(stderr, "[reinforce2-nirvana] Direct syscall neutralized rip=%p ret=%p orig=0x%llx\n",
                    r10_rip, ret_addr, (unsigned long long)rax_status);
            fflush(stderr);
        }
        return (uint64_t)0xC0000022ULL;
    }

    if (*(const uint8_t *)r10_rip != 0xC3) {
        return rax_status;
    }

    uintptr_t caller = (uintptr_t)ret_addr;
    if (!caller || caller < 0x10000ULL) return rax_status;
    if (nirvana_in_cached_range(caller)) return rax_status;

    MEMORY_BASIC_INFORMATION mbi;
    if (VirtualQuery(ret_addr, &mbi, sizeof(mbi)) && mbi.Type == MEM_IMAGE) {
        nirvana_cache_image_range(mbi.AllocationBase);
        return rax_status;
    }

    if (nirvana_note_denial_fn) nirvana_note_denial_fn();
    if (InterlockedIncrement(&nirvana_blocks) <= 32) {
        fprintf(stderr, "[reinforce2-nirvana] Indirect syscall neutralized rip=%p caller=%p image=0 orig=0x%llx\n",
                r10_rip, ret_addr, (unsigned long long)rax_status);
        fflush(stderr);
    }
    return (uint64_t)0xC0000022ULL;
}

extern void nirvana_bridge_asm(void);

__asm__(
    ".text\n"
    ".globl nirvana_bridge_asm\n"
    "nirvana_bridge_asm:\n"
    "    pushq %r10\n"
    "    pushfq\n"
    "    pushq %rcx\n"
    "    pushq %r11\n"

    "    movl nirvana_tls_byte_offset(%rip), %r11d\n"
    "    cmpq $0, %gs:(%r11)\n"
    "    jne .Lnirvana_pass\n"

    "    movq %r10, %rcx\n"
    "    subq nirvana_ntdll_base(%rip), %rcx\n"
    "    cmpq nirvana_ntdll_size(%rip), %rcx\n"
    "    jb .Lnirvana_in_ntdll\n"

    "    movq %r10, %rcx\n"
    "    subq nirvana_win32u_base(%rip), %rcx\n"
    "    cmpq nirvana_win32u_size(%rip), %rcx\n"
    "    jb .Lnirvana_pass\n"
    "    jmp .Lnirvana_slow\n"

    ".Lnirvana_in_ntdll:\n"
    "    cmpb $0xC3, (%r10)\n"
    "    jne .Lnirvana_pass\n"

    "    movq 0x20(%rsp), %rcx\n"
    "    subq nirvana_ntdll_base(%rip), %rcx\n"
    "    cmpq nirvana_ntdll_size(%rip), %rcx\n"
    "    jb .Lnirvana_pass\n"

    "    movq 0x20(%rsp), %rcx\n"
    "    subq nirvana_kbase_base(%rip), %rcx\n"
    "    cmpq nirvana_kbase_size(%rip), %rcx\n"
    "    jb .Lnirvana_pass\n"

    "    movq 0x20(%rsp), %rcx\n"
    "    subq nirvana_k32_base(%rip), %rcx\n"
    "    cmpq nirvana_k32_size(%rip), %rcx\n"
    "    jb .Lnirvana_pass\n"

    "    movq 0x20(%rsp), %rcx\n"
    "    subq nirvana_jvm_base(%rip), %rcx\n"
    "    cmpq nirvana_jvm_size(%rip), %rcx\n"
    "    jb .Lnirvana_pass\n"

    "    movq 0x20(%rsp), %rcx\n"
    "    subq nirvana_own_base(%rip), %rcx\n"
    "    cmpq nirvana_own_size(%rip), %rcx\n"
    "    jb .Lnirvana_pass\n"

    ".Lnirvana_slow:\n"
    "    movq $1, %gs:(%r11)\n"
    "    pushq %rax\n"
    "    pushq %rdx\n"
    "    pushq %r8\n"
    "    pushq %r9\n"
    "    pushq %rbp\n"
    "    movq %rsp, %rbp\n"
    "    andq $-16, %rsp\n"
    "    subq $0x90, %rsp\n"
    "    movdqu %xmm0, 0x20(%rsp)\n"
    "    movdqu %xmm1, 0x30(%rsp)\n"
    "    movdqu %xmm2, 0x40(%rsp)\n"
    "    movdqu %xmm3, 0x50(%rsp)\n"
    "    movdqu %xmm4, 0x60(%rsp)\n"
    "    movdqu %xmm5, 0x70(%rsp)\n"

    "    movq 0x40(%rbp), %rcx\n"
    "    movq 0x48(%rbp), %rdx\n"
    "    movq 0x20(%rbp), %r8\n"
    "    call nirvana_verify_syscall\n"
    "    movq %rax, 0x20(%rbp)\n"

    "    movdqu 0x20(%rsp), %xmm0\n"
    "    movdqu 0x30(%rsp), %xmm1\n"
    "    movdqu 0x40(%rsp), %xmm2\n"
    "    movdqu 0x50(%rsp), %xmm3\n"
    "    movdqu 0x60(%rsp), %xmm4\n"
    "    movdqu 0x70(%rsp), %xmm5\n"
    "    movq %rbp, %rsp\n"
    "    popq %rbp\n"
    "    popq %r9\n"
    "    popq %r8\n"
    "    popq %rdx\n"
    "    popq %rax\n"
    "    movl nirvana_tls_byte_offset(%rip), %r11d\n"
    "    movq $0, %gs:(%r11)\n"

    ".Lnirvana_pass:\n"
    "    popq %r11\n"
    "    popq %rcx\n"
    "    popfq\n"
    "    ret\n"
);

static int nirvana_install(
        HMODULE own_mod, HMODULE ntdll, HMODULE kbase, HMODULE k32, HMODULE jvm,
        int (*trusted_code_fn)(void *), void (*note_denial_fn)(void),
        NTSTATUS (NTAPI *set_info_proc)(HANDLE, ULONG, PVOID, ULONG)) {
    if (!own_mod || !ntdll || !set_info_proc) return 0;
    if (nirvana_install_tls == TLS_OUT_OF_INDEXES) nirvana_install_tls = TlsAlloc();
    DWORD guard_idx = TlsAlloc();
    if (guard_idx == TLS_OUT_OF_INDEXES || guard_idx >= 64) {
        if (guard_idx != TLS_OUT_OF_INDEXES) TlsFree(guard_idx);
        return 0;
    }
    nirvana_tls_byte_offset = (uint32_t)(0x1480u + guard_idx * 8u);
    nirvana_trusted_code_fn = trusted_code_fn;
    nirvana_note_denial_fn = note_denial_fn;
    nirvana_set_info_proc_raw = set_info_proc;

    uintptr_t b = 0; size_t s = 0;
    if (nirvana_get_module_span(ntdll, &b, &s)) { nirvana_ntdll_base = b; nirvana_ntdll_size = s; }
    if (kbase && nirvana_get_module_span(kbase, &b, &s)) { nirvana_kbase_base = b; nirvana_kbase_size = s; }
    if (k32 && nirvana_get_module_span(k32, &b, &s)) { nirvana_k32_base = b; nirvana_k32_size = s; }
    if (jvm && nirvana_get_module_span(jvm, &b, &s)) { nirvana_jvm_base = b; nirvana_jvm_size = s; }
    if (nirvana_get_module_span(own_mod, &b, &s)) { nirvana_own_base = b; nirvana_own_size = s; }
    HMODULE w32 = GetModuleHandleW(L"win32u.dll");
    if (w32 && nirvana_get_module_span(w32, &b, &s)) { nirvana_win32u_base = b; nirvana_win32u_size = s; }

    static const wchar_t *const preseed[] = {
        L"ucrtbase.dll", L"msvcrt.dll", L"advapi32.dll", L"user32.dll",
        L"gdi32.dll", L"rpcrt4.dll", L"sechost.dll", L"bcrypt.dll",
        L"ws2_32.dll", L"java.dll", L"nio.dll", L"net.dll", L"zip.dll", L"jimage.dll"
    };
    for (size_t i = 0; i < sizeof(preseed) / sizeof(preseed[0]); i++) {
        HMODULE hm = GetModuleHandleW(preseed[i]);
        if (hm) nirvana_cache_image_range((void *)hm);
    }

    transcen_process_instr_cb_info info;
    info.Version = 0;
    info.Reserved = 0;
    info.Callback = (PVOID)(uintptr_t)&nirvana_bridge_asm;

    InterlockedExchange(&nirvana_active, 1);
    if (nirvana_install_tls != TLS_OUT_OF_INDEXES) TlsSetValue(nirvana_install_tls, (void *)1);
    NTSTATUS st = set_info_proc(GetCurrentProcess(), 0x28  , &info, sizeof(info));
    if (nirvana_install_tls != TLS_OUT_OF_INDEXES) TlsSetValue(nirvana_install_tls, NULL);
    if (st < 0) {
        InterlockedExchange(&nirvana_active, 0);
        fprintf(stderr, "[reinforce2-nirvana] ProcessInstrumentationCallback install failed ntstatus=0x%08lx\n",
                (unsigned long)st);
        fflush(stderr);
        return 0;
    }
    fprintf(stderr, "[reinforce2-nirvana] ProcessInstrumentationCallback active (tlsSlot=%lu); direct & indirect syscalls guarded\n",
            (unsigned long)guard_idx);
    fflush(stderr);
    return 1;
}

static int nirvana_is_own_install_call(void) {
    return nirvana_install_tls != TLS_OUT_OF_INDEXES && TlsGetValue(nirvana_install_tls) != NULL;
}

static void nirvana_ensure_installed(void) {
    if (!InterlockedCompareExchange(&nirvana_active, 0, 0) || !nirvana_set_info_proc_raw) return;
    static ULONGLONG last_rearm_ms = 0;
    ULONGLONG now = GetTickCount64();
    if (now - last_rearm_ms < 500ULL) return;
    last_rearm_ms = now;
    transcen_process_instr_cb_info info;
    info.Version = 0;
    info.Reserved = 0;
    info.Callback = (PVOID)(uintptr_t)&nirvana_bridge_asm;
    if (nirvana_install_tls != TLS_OUT_OF_INDEXES) TlsSetValue(nirvana_install_tls, (void *)1);
    nirvana_set_info_proc_raw(GetCurrentProcess(), 0x28, &info, sizeof(info));
    if (nirvana_install_tls != TLS_OUT_OF_INDEXES) TlsSetValue(nirvana_install_tls, NULL);
}

static const uint64_t transcen_empty_sa_sentinel[16] = { 0 };
static uintptr_t g_saved_hotspot_vm_structs = 0;
static uintptr_t g_saved_hotspot_vm_types = 0;

uintptr_t reinforce2_saved_hotspot_vm_structs(void) { return g_saved_hotspot_vm_structs; }
uintptr_t reinforce2_saved_hotspot_vm_types(void) { return g_saved_hotspot_vm_types; }

static int reinforce2_blind_hotspot_sa_one(HMODULE jvm, FARPROC (WINAPI *raw_get_proc)(HMODULE, LPCSTR),
        const char *sym_name, uintptr_t *save_slot) {
    void *sym = (void *)raw_get_proc(jvm, sym_name);
    if (!sym) return 0;
    MEMORY_BASIC_INFORMATION mbi;
    if (!VirtualQuery(sym, &mbi, sizeof(mbi)) || mbi.State != MEM_COMMIT) return 0;
    uintptr_t orig = *(uintptr_t volatile *)sym;
    if (save_slot && !*save_slot && orig && orig != (uintptr_t)transcen_empty_sa_sentinel) {
        *save_slot = orig;
    }
    DWORD old_prot = 0;
    int need_prot = !(mbi.Protect & (PAGE_READWRITE | PAGE_WRITECOPY | PAGE_EXECUTE_READWRITE));
    if (!need_prot || VirtualProtect(sym, sizeof(void *), PAGE_READWRITE, &old_prot)) {
        *(void *volatile *)sym = (void *)transcen_empty_sa_sentinel;
        if (need_prot) VirtualProtect(sym, sizeof(void *), old_prot, &old_prot);
        return 1;
    }
    return 0;
}

static int reinforce2_blind_hotspot_sa(HMODULE jvm, FARPROC (WINAPI *raw_get_proc)(HMODULE, LPCSTR)) {
    if (!jvm || !raw_get_proc) return 0;
    int blinded = 0;
    blinded += reinforce2_blind_hotspot_sa_one(jvm, raw_get_proc, "gHotSpotVMStructs", &g_saved_hotspot_vm_structs);
    blinded += reinforce2_blind_hotspot_sa_one(jvm, raw_get_proc, "gHotSpotVMTypes", &g_saved_hotspot_vm_types);
    blinded += reinforce2_blind_hotspot_sa_one(jvm, raw_get_proc, "gHotSpotVMIntConstants", NULL);
    blinded += reinforce2_blind_hotspot_sa_one(jvm, raw_get_proc, "gHotSpotVMLongConstants", NULL);
    if (blinded > 0) {
        fprintf(stderr, "[reinforce2] Blinded %d/4 HotSpot Serviceability Agent export tables (gHotSpotVM*)\n", blinded);
        fflush(stderr);
    }
    return blinded;
}

#endif

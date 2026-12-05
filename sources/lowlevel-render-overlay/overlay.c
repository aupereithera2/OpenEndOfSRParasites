 typedef unsigned char      u8;
typedef unsigned short     u16;
typedef unsigned int       u32;
typedef unsigned long long u64;
typedef long long          i64;
typedef int                i32;
typedef void*              ptr;
void* memset(void* d, int c, u64 n) {
 u8* p = (u8*)d;
 while (n--) *p++ = (u8)c;
 return d;
 }
void* memcpy(void* d, const void* s, u64 n) {
 u8* a = (u8*)d;
 const u8* b = (const u8*)s;
 while (n--) *a++ = *b++;
 return d;
 }
static i32 streq(const char* a, const char* b) {
 while (*a && *a == *b) {
 a++;
 b++;
 }
 return *a == *b;
 }
static i32 streqi(const char* a, const char* b) {
    for (;
;
 a++, b++) {
        char x = *a, y = *b;
        if (x >= 'A' && x <= 'Z') x = (char)(x + 32);
        if (y >= 'A' && y <= 'Z') y = (char)(y + 32);
        if (x != y) return 0;
        if (!x) return 1;
    }
}
 u32 ssn_NtCreateFile, ssn_NtReadFile, ssn_NtWriteFile, ssn_NtClose,    ssn_NtAllocateVirtualMemory, ssn_NtDelayExecution, ssn_NtTerminateProcess,    ssn_NtUserGetDC, ssn_NtUserReleaseDC, ssn_NtUserGetAsyncKeyState,    ssn_NtGdiStretchDIBitsInternal, ssn_NtUserShowWindow, ssn_NtUserPeekMessage,    ssn_NtUserDispatchMessage, ssn_NtUserDestroyWindow, ssn_NtUserBeginPaint,    ssn_NtUserEndPaint, ssn_NtUserInvalidateRect, ssn_NtUserSetWindowsHookEx,    ssn_NtUserRegisterRawInputDevices, ssn_NtUserGetRawInputData, ssn_NtUserRegisterHotKey,    ssn_NtUserPostMessage, ssn_NtUserSetForegroundWindow, ssn_NtUserPostThreadMessage;
#define SBODY(sym) __asm__ volatile("movq %rcx, %r10\n\t" "movl " #sym "(%rip), %eax\n\t" "testb $1, 0x7ffe0308\n\t" "jne 1f\n\t" "syscall\n\t" "ret\n\t" "1:\n\t" "int $0x2e\n\t" "ret\n\t")
__attribute__((naked)) i64 sc_NtClose(u64 a1) {
 SBODY(ssn_NtClose);
 }
__attribute__((naked)) i64 sc_NtCreateFile(u64 a1, u64 a2, u64 a3, u64 a4, u64 a5, u64 a6,                                           u64 a7, u64 a8, u64 a9, u64 a10, u64 a11) {
 SBODY(ssn_NtCreateFile);
 }
__attribute__((naked)) i64 sc_NtReadFile(u64 a1, u64 a2, u64 a3, u64 a4, u64 a5, u64 a6,                                         u64 a7, u64 a8, u64 a9) {
 SBODY(ssn_NtReadFile);
 }
__attribute__((naked)) i64 sc_NtWriteFile(u64 a1, u64 a2, u64 a3, u64 a4, u64 a5, u64 a6,                                          u64 a7, u64 a8, u64 a9) {
 SBODY(ssn_NtWriteFile);
 }
__attribute__((naked)) i64 sc_NtAllocateVirtualMemory(u64 a1, u64 a2, u64 a3, u64 a4, u64 a5, u64 a6) {
 SBODY(ssn_NtAllocateVirtualMemory);
 }
__attribute__((naked)) i64 sc_NtDelayExecution(u64 a1, u64 a2) {
 SBODY(ssn_NtDelayExecution);
 }
__attribute__((naked)) i64 sc_NtTerminateProcess(u64 a1, u64 a2) {
 SBODY(ssn_NtTerminateProcess);
 }
__attribute__((naked)) i64 sc_NtUserGetDC(u64 a1) {
 SBODY(ssn_NtUserGetDC);
 }
__attribute__((naked)) i64 sc_NtUserReleaseDC(u64 a1, u64 a2) {
 SBODY(ssn_NtUserReleaseDC);
 }
__attribute__((naked)) i64 sc_NtUserGetAsyncKeyState(u64 a1) {
 SBODY(ssn_NtUserGetAsyncKeyState);
 }
__attribute__((naked)) i64 sc_NtUserShowWindow(u64 a1, u64 a2) {
 SBODY(ssn_NtUserShowWindow);
 }
__attribute__((naked)) i64 sc_NtUserPeekMessage(u64 a1, u64 a2, u64 a3, u64 a4, u64 a5) {
 SBODY(ssn_NtUserPeekMessage);
 }
__attribute__((naked)) i64 sc_NtUserDispatchMessage(u64 a1) {
 SBODY(ssn_NtUserDispatchMessage);
 }
__attribute__((naked)) i64 sc_NtUserDestroyWindow(u64 a1) {
 SBODY(ssn_NtUserDestroyWindow);
 }
__attribute__((naked)) i64 sc_NtUserBeginPaint(u64 a1, u64 a2) {
 SBODY(ssn_NtUserBeginPaint);
 }
__attribute__((naked)) i64 sc_NtUserEndPaint(u64 a1, u64 a2) {
 SBODY(ssn_NtUserEndPaint);
 }
__attribute__((naked)) i64 sc_NtUserInvalidateRect(u64 a1, u64 a2, u64 a3) {
 SBODY(ssn_NtUserInvalidateRect);
 }
 __attribute__((naked)) i64 sc_NtUserSetWindowsHookEx(u64 a1, u64 a2, u64 a3, u64 a4, u64 a5, u64 a6){
 SBODY(ssn_NtUserSetWindowsHookEx);
 }
 __attribute__((naked)) i64 sc_NtUserRegisterRawInputDevices(u64 a1, u64 a2, u64 a3){
 SBODY(ssn_NtUserRegisterRawInputDevices);
 }
__attribute__((naked)) i64 sc_NtUserGetRawInputData(u64 a1, u64 a2, u64 a3, u64 a4, u64 a5){
 SBODY(ssn_NtUserGetRawInputData);
 }
 __attribute__((naked)) i64 sc_NtUserRegisterHotKey(u64 a1, u64 a2, u64 a3, u64 a4){
 SBODY(ssn_NtUserRegisterHotKey);
 }
__attribute__((naked)) i64 sc_NtUserPostMessage(u64 a1, u64 a2, u64 a3, u64 a4){
 SBODY(ssn_NtUserPostMessage);
 }
__attribute__((naked)) i64 sc_NtUserSetForegroundWindow(u64 a1){
 SBODY(ssn_NtUserSetForegroundWindow);
 }
__attribute__((naked)) i64 sc_NtUserPostThreadMessage(u64 a1, u64 a2, u64 a3, u64 a4){
 SBODY(ssn_NtUserPostThreadMessage);
 }
__attribute__((naked)) i64 sc_NtGdiStretchDIBitsInternal(u64 a1, u64 a2, u64 a3, u64 a4, u64 a5,                                                         u64 a6, u64 a7, u64 a8, u64 a9, u64 a10,                                                         u64 a11, u64 a12, u64 a13, u64 a14, u64 a15,                                                         u64 a16) {
 SBODY(ssn_NtGdiStretchDIBitsInternal);
 }
 typedef struct {
 u16 Length;
 u16 MaximumLength;
 u16* Buffer;
 }
 USTR;
static ptr peb(void) {
 ptr p;
 __asm__ volatile ("movq %%gs:0x60, %0" : "=r"(p));
 return p;
 }
static u64 cur_pid(void) {
 u64 p;
 __asm__ volatile ("movq %%gs:0x40, %0" : "=r"(p));
 return p;
 }
static u32 last_err(void) {
 u32 e;
 __asm__ volatile ("movl %%gs:0x68, %0" : "=r"(e));
 return e;
 }
static ptr params(void) {
 return *(ptr*)((u8*)peb() + 0x20);
 }
static ptr stdout_h(void) {
 return *(ptr*)((u8*)params() + 0x28);
 }
static USTR cwd_u(void) {
 return *(USTR*)((u8*)params() + 0x38);
 }
static u8* find_module(const char* name) {
    u8* ldr = *(u8**)((u8*)peb() + 0x18);
    u8* head = ldr + 0x20;
    u8* cur = *(u8**)head;
    int guard = 0;
    while (cur != head && guard++ < 512) {
        u8* ent = cur - 0x10;
        u8* base = *(u8**)(ent + 0x30);
        USTR* nm = (USTR*)(ent + 0x58);
        if (nm->Buffer) {
            char buf[64];
 int i, n = nm->Length / 2;
            if (n > 63) n = 63;
            for (i = 0;
 i < n;
 i++) buf[i] = (char)(u8)nm->Buffer[i];
            buf[n] = 0;
            if (streqi(buf, name)) return base;
        }
        cur = *(u8**)cur;
    }
    return 0;
}
typedef struct {
 const char* name;
 u32* target;
 }
 SymEnt;
static u8* file_rva(u8* d, u32 rva) {
    u32 e = *(u32*)(d + 0x3C);
    u16 nsec = *(u16*)(d + e + 6);
    u16 optsz = *(u16*)(d + e + 20);
    u8* sec = d + e + 24 + optsz;
    int i;
    for (i = 0;
 i < nsec;
 i++) {
        u8* s = sec + i * 40;
        u32 va = *(u32*)(s + 12), vs = *(u32*)(s + 8);
        u32 raw = *(u32*)(s + 20), rs = *(u32*)(s + 16);
        u32 sz = vs > rs ? vs : rs;
        if (rva >= va && rva < va + sz) return d + raw + (rva - va);
    }
    return 0;
}
#define ATIMG(img, isfile, rva) ((isfile) ? file_rva((img), (u32)(rva)) : ((img) + (rva)))
static u8* pe_lookup(u8* img, int isfile, const char* want, int depth) {
    u32 e, exp_rva, exp_sz, nnames, afunc, aname, aord, k;
    u8* nt;
 u8* opt;
 u8* ex;
 u32 ddoff;
    u32* fnnames;
 u16* ords;
 u32* funcs;
    if (!img || depth > 4) return 0;
    e = *(u32*)(img + 0x3C);
    nt = img + e;
    opt = nt + 24;
    ddoff = (*(u16*)(nt + 24) == 0x20B) ? 0x70 : 0x60;
    exp_rva = *(u32*)(opt + ddoff);
    exp_sz  = *(u32*)(opt + ddoff + 4);
    if (!exp_rva) return 0;
    ex = ATIMG(img, isfile, exp_rva);
    if (!ex) return 0;
    nnames = *(u32*)(ex + 0x18);
    afunc = *(u32*)(ex + 0x1C);
 aname = *(u32*)(ex + 0x20);
 aord = *(u32*)(ex + 0x24);
    fnnames = (u32*)ATIMG(img, isfile, aname);
    ords    = (u16*)ATIMG(img, isfile, aord);
    funcs   = (u32*)ATIMG(img, isfile, afunc);
    if (!fnnames || !ords || !funcs) return 0;
    for (k = 0;
 k < nnames;
 k++) {
        const char* nm = (const char*)ATIMG(img, isfile, fnnames[k]);
        u32 rva;
        if (!nm || !streq(nm, want)) continue;
        rva = funcs[ords[k]];
        if (rva >= exp_rva && rva < exp_rva + exp_sz) {
                         const char* fwd = (const char*)ATIMG(img, isfile, rva);
            char dll[80], fn[128];
 int i = 0, j = 0, L;
            while (fwd[i] && fwd[i] != '.' && j < 63) dll[j++] = fwd[i++];
            dll[j] = 0;
            if (fwd[i] == '.') i++;
            j = 0;
            while (fwd[i] && j < 127) fn[j++] = fwd[i++];
            fn[j] = 0;
            L = 0;
 while (dll[L]) L++;
            if (!(L >= 4 && ((dll[L-4]|32) == 'd') && ((dll[L-3]|32) == 'l') && ((dll[L-2]|32) == 'l'))) {
                const char* sfx = ".dll";
 int s = 0;
                while (sfx[s] && L < 76) dll[L++] = sfx[s++];
                dll[L] = 0;
            }
            return pe_lookup(find_module(dll), 0, fn, depth + 1);
        }
        return ATIMG(img, isfile, rva);
    }
    return 0;
}
static u8* pe_addr(u8* img, int isfile, const char* want) {
 return pe_lookup(img, isfile, want, 0);
 }
 static ptr g_stdout, g_log;
static u8  g_buf[8192];
static u32 g_len;
void log_flush(void) {
    if (!g_len) return;
    if (g_stdout) {
 u8 io[16];
 i64 off = 0;
 memset(io, 0, 16);
                    sc_NtWriteFile((u64)g_stdout, 0, 0, 0, (u64)io, (u64)g_buf, g_len, (u64)&off, 0);
 }
    if (g_log)    {
 u8 io[16];
 memset(io, 0, 16);
                    sc_NtWriteFile((u64)g_log, 0, 0, 0, (u64)io, (u64)g_buf, g_len, 0, 0);
 }
    g_len = 0;
}
void log_c(char c) {
 if (g_len == sizeof g_buf) log_flush();
 g_buf[g_len++] = (u8)c;
 }
void log_s(const char* s) {
 while (*s) log_c(*s++);
 }
void log_u64(u64 v) {
    char b[24];
 int i = 24;
    if (!v) {
 log_c('0');
 return;
 }
    while (v) {
 b[--i] = (char)('0' + (v % 10));
 v /= 10;
 }
    while (i < 24) log_c(b[i++]);
}
 typedef struct {
 u32 Length;
 ptr RootDirectory;
 USTR* ObjectName;
 u32 Attributes;
                 ptr SecurityDescriptor;
 ptr SecurityQualityOfService;
 }
 OBJA;
typedef struct {
 ptr Status;
 ptr Information;
 }
 IOSB;
static u8  g_arena[1];
static u8* g_abase;
 static u64 g_aused, g_asize;
static void* arena_alloc(u64 n, u64 align) {
    u64 p = (g_aused + align - 1) & ~(align - 1);
    if (p + n > g_asize) {
 log_s("FATAL arena\n");
 log_flush();
 sc_NtTerminateProcess((u64)-1, 1);
 }
    g_aused = p + n;
    return g_abase + p;
}
static void arena_init(u64 bytes) {
    ptr base = 0;
 u64 sz = bytes;
    if (sc_NtAllocateVirtualMemory((u64)-1, (u64)&base, 0, (u64)&sz, 0x3000, 4) < 0 || !base)        sc_NtTerminateProcess((u64)-1, 2);
    g_abase = (u8*)base;
 g_asize = sz;
 g_aused = 0;
}
static u16  g_ntbuf[1024];
static USTR g_nt;
static USTR make_nt(const char* dos) {
    u32 n = 0, i;
    USTR c = cwd_u();
    g_ntbuf[n++] = '\\';
 g_ntbuf[n++] = '?';
 g_ntbuf[n++] = '?';
 g_ntbuf[n++] = '\\';
    if (dos[0] && dos[1] == ':') {
 for (i = 0;
 dos[i];
 i++) g_ntbuf[n++] = (u16)(u8)dos[i];
 }
    else {
        for (i = 0;
 i < c.Length / 2;
 i++) g_ntbuf[n++] = c.Buffer[i];
        if (n && g_ntbuf[n - 1] == '\\' && dos[0] == '\\') dos++;
        for (i = 0;
 dos[i];
 i++) g_ntbuf[n++] = (u16)(u8)dos[i];
    }
    g_nt.Length = (u16)(n * 2);
 g_nt.MaximumLength = (u16)(n * 2);
 g_nt.Buffer = g_ntbuf;
    return g_nt;
}
static ptr nt_open(const char* dos, u32 access, u32 disp) {
    OBJA oa;
 IOSB io;
 ptr h = 0;
 i64 alloc = 0;
    USTR nt = make_nt(dos);
    memset(&oa, 0, sizeof oa);
    oa.Length = sizeof oa;
 oa.ObjectName = &nt;
 oa.Attributes = 0x40;
    if (sc_NtCreateFile((u64)&h, access, (u64)&oa, (u64)&io, (u64)&alloc, 0x80, 1, disp, 0x60, 0, 0) < 0)        return 0;
    return h;
}
 static char* exe_relative(const char* name) {
    static char out[600];
    USTR ip = *(USTR*)((u8*)params() + 0x60);
             int n = ip.Length / 2, i, last = -1, o = 0;
    for (i = 0;
 i < n;
 i++) if (ip.Buffer[i] == '\\' || ip.Buffer[i] == '/') last = i;
    for (i = 0;
 i <= last && o < 590;
 i++) out[o++] = (char)(u8)ip.Buffer[i];
    for (i = 0;
 name[i] && o < 599;
 i++) out[o++] = name[i];
    out[o] = 0;
    return out;
}
static u64 nt_read_all(const char* dos, u8* dst, u64 cap) {
    ptr h = nt_open(dos, 0x00120089u, 1);
 u64 got = 0;
    if (!h) return 0;
    while (got < cap) {
        IOSB io;
 i64 off = 0;
        u32 want = (u32)((cap - got) > (1u << 20) ? (1u << 20) : (cap - got));
        i32 st = (i32)sc_NtReadFile((u64)h, 0, 0, 0, (u64)&io, (u64)(dst + got), want, (u64)&off, 0);
        if (st < 0 || !io.Information) break;
        got += (u64)io.Information;
        if ((u64)io.Information < want) break;
    }
    sc_NtClose((u64)h);
    return got;
}
static void nt_write_all(const char* dos, const u8* data, u64 len) {
    ptr h = nt_open(dos, 0x00120116u, 5);
 IOSB io;
 i64 off = 0;
    if (!h) {
 log_s("cannot create ");
 log_s(dos);
 log_c('\n');
 return;
 }
    sc_NtWriteFile((u64)h, 0, 0, 0, (u64)&io, (u64)data, (u32)len, (u64)&off, 0);
    sc_NtClose((u64)h);
}

#define F_PI 3.14159265358979f
static inline float fcos(float x) {
    float k = x * (1.0f / (2.0f * F_PI));
    int ki = (int)(k + (k >= 0.0f ? 0.5f : -0.5f));
    float x2, s = 1.0f;
    x -= (float)ki * (2.0f * F_PI);
    if (x >  F_PI * 0.5f) {
 x =  F_PI - x;
 s = -1.0f;
 }
    else if (x < -F_PI * 0.5f) {
 x = -F_PI - x;
 s = -1.0f;
 }
    x2 = x * x;
    return s * (1.0f + x2 * (-5.0e-1f + x2 * (4.1666667e-2f + x2 * (-1.3888889e-3f +        x2 * (2.4801587e-5f + x2 * (-2.7557319e-7f))))));
}
 static const u8 g_zig[64] = {
     0, 1, 8,16, 9, 2, 3,10,  17,24,32,25,18,11, 4, 5,    12,19,26,33,40,48,41,34,  27,20,13, 6, 7,14,21,28,    35,42,49,56,57,50,43,36,  29,22,15,23,30,37,44,51,    58,59,52,45,38,31,39,46,  53,60,61,54,47,55,62,63}
;
typedef struct {
 const u8* p;
 const u8* end;
 u32 buf;
 int cnt;
 int hit;
 }
 BR;
static void br_init(BR* b, const u8* p, const u8* e) {
 b->p = p;
 b->end = e;
 b->buf = 0;
 b->cnt = 0;
 b->hit = 0;
 }
static void br_fill(BR* b) {
    while (b->cnt <= 24) {
        u32 v = 0;
        if (b->p < b->end) {
            v = *b->p++;
            if (v == 0xFF) {
                if (b->p < b->end && *b->p == 0x00) b->p++;
                else {
 b->p--;
 b->hit = 1;
 v = 0;
 }
            }
        }
 else b->hit = 1;
        b->buf = (b->buf << 8) | v;
        b->cnt += 8;
    }
}
static int br_bits(BR* b, int n) {
    if (n <= 0) return 0;
    if (b->cnt < n) br_fill(b);
    b->cnt -= n;
    return (int)((b->buf >> b->cnt) & (u32)((1u << n) - 1u));
}
typedef struct {
 u8 bits[17];
 u8 vals[256];
 int mincode[17];
 int maxcode[18];
 int valptr[17];
 }
 Huff;
static void huff_build(Huff* h) {
    int l, i, p = 0, code = 0, si;
    int huffcode[257], huffsize[257];
    for (l = 1;
 l <= 16;
 l++)        for (i = 0;
 i < h->bits[l];
 i++) huffsize[p++] = l;
    huffsize[p] = 0;
    p = 0;
 si = huffsize[0];
 code = 0;
    while (huffsize[p]) {
        while (huffsize[p] == si) huffcode[p++] = code++;
        code <<= 1;
 si++;
    }
    p = 0;
    for (l = 1;
 l <= 16;
 l++) {
        if (h->bits[l]) {
            h->valptr[l]  = p;
 h->mincode[l] = huffcode[p];
            p += h->bits[l];
   h->maxcode[l] = huffcode[p - 1];
        }
 else h->maxcode[l] = -1;
    }
    h->maxcode[17] = 0x0FFFFFFF;
}
static int huff_decode(BR* br, const Huff* h) {
    int code = br_bits(br, 1), len = 1;
    while (code > h->maxcode[len]) {
        code = (code << 1) | br_bits(br, 1);
        if (++len > 16) return 0;
    }
    return h->vals[h->valptr[len] + code - h->mincode[len]];
}
static inline int br_extend(BR* br, int n) {
    int v;
    if (n == 0) return 0;
    v = br_bits(br, n);
    if (v < (1 << (n - 1))) v += 1 - (1 << n);
    return v;
}
static float g_ct[8][8];
static void idct_init(void) {
    int x, u;
    for (x = 0;
 x < 8;
 x++)        for (u = 0;
 u < 8;
 u++)            g_ct[x][u] = fcos((float)((2 * x + 1) * u) * (F_PI / 16.0f));
}
static void idct8x8(const short* in, float* out) {
    float tmp[64];
 int x, y, u, v;
    for (y = 0;
 y < 8;
 y++)        for (x = 0;
 x < 8;
 x++) {
            float s = 0.0f;
            for (u = 0;
 u < 8;
 u++) {
                float cu = (u == 0) ? 0.70710678f : 1.0f;
                s += cu * (float)in[y * 8 + u] * g_ct[x][u];
            }
            tmp[y * 8 + x] = s * 0.5f;
        }
    for (x = 0;
 x < 8;
 x++)        for (y = 0;
 y < 8;
 y++) {
            float s = 0.0f;
            for (v = 0;
 v < 8;
 v++) {
                float cv = (v == 0) ? 0.70710678f : 1.0f;
                s += cv * tmp[v * 8 + x] * g_ct[y][v];
            }
            out[y * 8 + x] = s * 0.5f;
        }
}
typedef struct {
 int id, hs, vs, tq, td, ta, bw, bh;
 u8* plane;
 }
 Comp;
typedef struct {
    int width, height, ncomp, restart_interval, hmax, vmax;
    u16 qt[4][64];
    Huff hdc[4], hac[4];
    Comp comp[4];
    u32* rgb;
}
 JPG;
static int jpeg_decode(JPG* j, const u8* d, u64 n) {
    u64 i = 2;
    const u8* scan = 0;
 u64 scanlen = 0;
    int mcux, mcuy, mx, my, ci, k;
    short blk[64];
 float out[64];
    int pred[4];
    BR br;
    memset(j, 0, sizeof *j);
    while (i + 3 < n) {
        u32 marker, len;
        if (d[i] != 0xFF) {
 i++;
 continue;
 }
        marker = d[i + 1];
        if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
 i += 2;
 continue;
 }
        if (marker == 0xD9) break;
        len = ((u32)d[i + 2] << 8) | d[i + 3];
        {
 const u8* s = d + i + 4;
 u32 sl = len - 2;
          if (marker == 0xDB) {
              u32 p = 0;
              while (p < sl) {
                  int pq = s[p] >> 4, tq = s[p] & 15;
 p++;
                  for (k = 0;
 k < 64;
 k++) {
                      if (pq) {
 j->qt[tq][k] = (u16)((s[p] << 8) | s[p + 1]);
 p += 2;
 }
                      else    {
 j->qt[tq][k] = (u16)s[p];
 p++;
 }
                  }
              }
          }
 else if (marker == 0xC4) {
              u32 p = 0;
              while (p < sl) {
                  int tc = s[p] >> 4, th = s[p] & 15, t;
 p++;
                  {
 Huff* h = tc ? &j->hac[th] : &j->hdc[th];
                    int total = 0;
                    for (t = 1;
 t <= 16;
 t++) {
 h->bits[t] = s[p + t - 1];
 total += s[p + t - 1];
 }
                    p += 16;
                    for (t = 0;
 t < total;
 t++) h->vals[t] = s[p + t];
                    p += total;
                    huff_build(h);
 }
              }
          }
 else if (marker == 0xC0 || marker == 0xC1) {
              j->height = ((int)s[1] << 8) | s[2];
              j->width  = ((int)s[3] << 8) | s[4];
              j->ncomp  = s[5];
              for (ci = 0;
 ci < j->ncomp;
 ci++) {
                  j->comp[ci].id = s[6 + ci * 3];
                  j->comp[ci].hs = s[7 + ci * 3] >> 4;
                  j->comp[ci].vs = s[7 + ci * 3] & 15;
                  j->comp[ci].tq = s[8 + ci * 3];
              }
          }
 else if (marker == 0xC2) {
 log_s("progressive not supported\n");
 return 0;
 }
          else if (marker == 0xDD) {
 j->restart_interval = ((int)s[0] << 8) | s[1];
 }
          else if (marker == 0xDA) {
              int ns = s[0], t;
              for (t = 0;
 t < ns;
 t++) {
                  int cid = s[1 + t * 2], tt = s[2 + t * 2];
                  for (ci = 0;
 ci < j->ncomp;
 ci++)                      if (j->comp[ci].id == cid) {
 j->comp[ci].td = tt >> 4;
 j->comp[ci].ta = tt & 15;
 }
              }
              if (s[1 + ns * 2] != 0 || s[2 + ns * 2] != 63) {
 log_s("unsupported scan\n");
 return 0;
 }
                             scan = s + 4 + ns * 2;
              {
 u64 e = (u64)(scan - d);
                while (e + 1 < n) {
 if (d[e] == 0xFF && d[e + 1] != 0x00 && !(d[e+1] >= 0xD0 && d[e+1] <= 0xD7)) break;
 e++;
 }
                scanlen = e - (u64)(scan - d);
 }
              i = (u64)(scan - d) + scanlen;
              break;
          }
        }
        i += 2 + len;
    }
    if (!scan || !j->width) return 0;
    j->hmax = 1;
 j->vmax = 1;
    for (ci = 0;
 ci < j->ncomp;
 ci++) {
        if (j->comp[ci].hs > j->hmax) j->hmax = j->comp[ci].hs;
        if (j->comp[ci].vs > j->vmax) j->vmax = j->comp[ci].vs;
    }
    mcux = (j->width  + j->hmax * 8 - 1) / (j->hmax * 8);
    mcuy = (j->height + j->vmax * 8 - 1) / (j->vmax * 8);
    for (ci = 0;
 ci < j->ncomp;
 ci++) {
        Comp* c = &j->comp[ci];
        c->bw = mcux * c->hs;
 c->bh = mcuy * c->vs;
        c->plane = (u8*)arena_alloc((u64)c->bw * 8 * c->bh * 8, 64);
    }
    br_init(&br, scan, scan + scanlen);
    for (ci = 0;
 ci < 4;
 ci++) pred[ci] = 0;
    for (my = 0;
 my < mcuy;
 my++)        for (mx = 0;
 mx < mcux;
 mx++)            for (ci = 0;
 ci < j->ncomp;
 ci++) {
                Comp* c = &j->comp[ci];
                int h, v;
                for (v = 0;
 v < c->vs;
 v++)                    for (h = 0;
 h < c->hs;
 h++) {
                        const Huff* hd = &j->hdc[c->td];
                        const Huff* ha = &j->hac[c->ta];
                        int t, kk, px, py;
 u8* dst;
                        for (kk = 0;
 kk < 64;
 kk++) blk[kk] = 0;
                        t = huff_decode(&br, hd);
                        if (t) pred[ci] += br_extend(&br, t);
                        blk[0] = (short)(pred[ci] * (int)j->qt[c->tq][0]);
                        kk = 1;
                        while (kk < 64) {
                            int rs = huff_decode(&br, ha);
                            int sz = rs & 15, run = rs >> 4;
                            if (!sz) {
 if (run != 15) break;
 kk += 16;
 continue;
 }
                            kk += run;
                            if (kk > 63) break;
                            blk[g_zig[kk]] = (short)(br_extend(&br, sz) * (int)j->qt[c->tq][kk]);
                            kk++;
                        }
                        idct8x8(blk, out);
                        dst = c->plane + (u64)((my * c->vs + v) * 8) * (u64)(c->bw * 8) + (u32)((mx * c->hs + h) * 8);
                        for (py = 0;
 py < 8;
 py++)                            for (px = 0;
 px < 8;
 px++) {
                                int s = (int)(out[py * 8 + px] + 128.5f);
                                if (s < 0) s = 0;
                                if (s > 255) s = 255;
                                dst[(u64)py * (u64)(c->bw * 8) + (u32)px] = (u8)s;
                            }
                    }
            }
    {
        int W = j->width, H = j->height;
        u8* yp = j->comp[0].plane;
 int ys = j->comp[0].bw * 8;
        u8* cp0 = j->comp[1].plane;
 u8* cp1 = j->comp[2].plane;
        int cs0 = j->comp[1].bw * 8, cs1 = j->comp[2].bw * 8;
        int cbh = j->comp[1].bh * 8, crh = j->comp[2].bh * 8;
        int cbw = j->comp[1].bw * 8, crw = j->comp[2].bw * 8;
        j->rgb = (u32*)arena_alloc((u64)W * H * 4, 64);
        for (k = 0;
 k < H;
 k++) {
            float sv = ((float)k - 0.5f) * 0.5f;
            int v0 = (int)sv;
 if (sv < 0.0f && (float)v0 != sv) v0--;
            float fv = sv - (float)v0;
            int v1 = v0 + 1;
            int v0b = v0 < 0 ? 0 : v0, v1b = v1 < 0 ? 0 : v1;
            int v0c = v0b >= cbh ? cbh - 1 : v0b, v1c = v1b >= cbh ? cbh - 1 : v1b;
            int v0r = v0b >= crh ? crh - 1 : v0b, v1r = v1b >= crh ? crh - 1 : v1b;
            int xx;
            for (xx = 0;
 xx < W;
 xx++) {
                float su = ((float)xx - 0.5f) * 0.5f;
                int u0 = (int)su;
 if (su < 0.0f && (float)u0 != su) u0--;
                float fu = su - (float)u0;
                int u1 = u0 + 1;
                int u0b = u0 < 0 ? 0 : u0, u1b = u1 < 0 ? 0 : u1;
                int u0c = u0b >= cbw ? cbw - 1 : u0b, u1c = u1b >= cbw ? cbw - 1 : u1b;
                int u0r = u0b >= crw ? crw - 1 : u0b, u1r = u1b >= crw ? crw - 1 : u1b;
                float cb = (cp0[(u64)v0c * cs0 + u0c] * (1 - fu) + cp0[(u64)v0c * cs0 + u1c] * fu) * (1 - fv)                         + (cp0[(u64)v1c * cs0 + u0c] * (1 - fu) + cp0[(u64)v1c * cs0 + u1c] * fu) * fv;
                float cr = (cp1[(u64)v0r * cs1 + u0r] * (1 - fu) + cp1[(u64)v0r * cs1 + u1r] * fu) * (1 - fv)                         + (cp1[(u64)v1r * cs1 + u0r] * (1 - fu) + cp1[(u64)v1r * cs1 + u1r] * fu) * fv;
                int Y = yp[(u64)k * ys + xx];
                int cb8 = (int)cb - 128, cr8 = (int)cr - 128;
                int R = Y + ((91881 * cr8) >> 16);
                int G = Y - ((22554 * cb8 + 46802 * cr8) >> 16);
                int B = Y + ((116130 * cb8) >> 16);
                if (R < 0) R = 0;
 if (R > 255) R = 255;
                if (G < 0) G = 0;
 if (G > 255) G = 255;
                if (B < 0) B = 0;
 if (B > 255) B = 255;
                j->rgb[(u64)k * W + xx] = ((u32)R << 16) | ((u32)G << 8) | (u32)B;
            }
        }
    }
    return 1;
}
 typedef struct {
 u32 biSize;
 i32 biWidth, biHeight;
 u16 biPlanes, biBitCount;
                 u32 biCompression, biSizeImage;
 i32 biXPelsPerMeter, biYPelsPerMeter;
                 u32 biClrUsed, biClrImportant;
 }
 BMIH;
typedef struct {
 BMIH h;
 u32 colors[1];
 }
 BMI;
 typedef struct {
 ptr hwnd;
 u32 message;
 u32 pad;
 u64 wParam;
 i64 lParam;
 u32 time;
 i32 px, py;
 }
 MSG;
 typedef struct {
 ptr hdc;
 i32 fErase;
 i32 pad0;
 i32 l, t, r, b;
 i32 fRestore, fIncUpdate;
 u8 rsv[32];
 }
 PS;
__declspec(dllimport) int  ShowWindow(ptr, int);
__declspec(dllimport) int  InvalidateRect(ptr, const void*, int);
__declspec(dllimport) int  UpdateWindow(ptr);
__declspec(dllimport) int  GetClientRect(ptr, void*);
__declspec(dllimport) int  GetWindowRect(ptr, void*);
__declspec(dllimport) int  IsWindowVisible(ptr);
__declspec(dllimport) int  RegisterHotKey(ptr, int, u32, u32);
__declspec(dllimport) int  UnregisterHotKey(ptr, int);
__declspec(dllimport) int  RegisterRawInputDevices(const void*, u32, u32);
__declspec(dllimport) u32  GetRawInputData(ptr, u32, void*, u32*, u32);
__declspec(dllimport) int  PeekMessageW(void*, ptr, u32, u32, u32);
__declspec(dllimport) i64  DispatchMessageW(const void*);
__declspec(dllimport) int  MessageBoxW(ptr, const u16*, const u16*, u32);
__declspec(dllimport) u32  GetLastError(void);

__declspec(dllimport) u64  GetTickCount64(void);
__declspec(dllimport) void SetLastError(u32);
__declspec(dllimport) ptr  FindWindowW(const u16*, const u16*);
__declspec(dllimport) int  PostMessageW(ptr, u32, u64, i64);
static ptr g_hwnd;
static u32* g_pix;
             static int  g_w, g_h;
          static int  g_dw, g_dh, g_dx, g_dy;
    static BMI  g_bmi;
static int  g_visible, g_quit, g_hotkey;
static int  g_last_toggle = -100;
static u8*  g_regclass;
        static u8*  g_createwin;
       static u8*  g_getmetrics;
      static u8*  g_setdpiaware;
     static u8*  g_sethook;
         static u8*  g_callnexthook;
    static u8*  g_gdi_sd;
          static u8*  g_defwndproc;
      static i64  g_last_raw, g_last_gdi;
 typedef struct {
 u32 vkCode, scanCode, flags, time;
 u64 extra;
 }
 KBDLL;
 static u32 g_hook_calls;
static u32 g_nmsg, g_lastmsg, g_nhot, g_nraw, g_ninput;
static i64 hook_proc(int nCode, u64 wParam, i64 lParam) {
    g_hook_calls++;
    if (nCode == 0 && lParam) {
                                 u32 vk = ((const KBDLL*)(u64)lParam)->vkCode;
        if (wParam == 0x0100 || wParam == 0x0104) {
                 if (vk == 0x4D) g_hotkey = 1;
                           else if (vk == 0x1B) g_quit = 1;
                    }
    }
    return 0;
}
static i64 wnd_proc(ptr hwnd, u32 m, u64 wp, i64 lp) {
    (void)hwnd;
 (void)lp;
    if (m == 0x0081) return 1;
                              if (m == 0x0100 || m == 0x0104) {
                      if (wp == 0x4D) g_hotkey = 1;
                      else if (wp == 0x1B) g_quit = 1;
                   return 0;
    }
    if (m == 0x000F) {
                                     PS ps;
 memset(&ps, 0, sizeof ps);
        {
 int cr[4];
 int wr[4];
          GetClientRect(hwnd, cr);
 GetWindowRect(hwnd, wr);
          log_s("  [rect] client=");
 log_u64((u64)cr[2]);
 log_c('x');
 log_u64((u64)cr[3]);
          log_s(" window=");
 log_u64((u64)wr[2]);
 log_c('x');
 log_u64((u64)wr[3]);
          log_s(" at ");
 log_u64((u64)wr[0]);
 log_c(',');
 log_u64((u64)wr[1]);
          log_s(" visible=");
 log_u64((u64)IsWindowVisible(hwnd));
 log_c('\n');
 log_flush();
 }
        {
 ptr dc = (ptr)sc_NtUserBeginPaint((u64)hwnd, (u64)&ps);
          if (dc) {
              u64 H = (u64)dc, B = (u64)g_pix, M = (u64)&g_bmi;
                             g_last_raw = sc_NtGdiStretchDIBitsInternal(H, g_dx, g_dy, g_dw, g_dh,                                                         0, 0, g_w, g_h,                                                         B, M, 0x00CC0020u  ,                                                         0  ,                                                         0, 0, 0);
                             if (g_last_raw < g_h && g_gdi_sd) {
                  typedef int (*PFN_SD)(ptr, int, int, int, int, int, int, int, int,                                        const void*, const BMI*, u32, u32);
                  g_last_gdi = ((PFN_SD)g_gdi_sd)(dc, g_dx, g_dy, g_dw, g_dh, 0, 0, g_w, g_h,                                                  g_pix, &g_bmi, 0, 0x00CC0020u);
                  log_s("  raw blit insufficient (");
 log_u64((u64)g_last_raw);
                  log_s(") -> gdi fallback copied ");
 log_u64((u64)g_last_gdi);
                  log_s(" scan lines\n");
 log_flush();
              }
              sc_NtUserEndPaint((u64)hwnd, (u64)&ps);
          }
 }
        return 0;
    }
    if (m == 0x0002) {
 g_quit = 1;
 return 0;
 }
              if (g_defwndproc)        return ((i64 (*)(ptr, u32, u64, i64))g_defwndproc)(hwnd, m, wp, lp);
    return 0;
}
static void overlay_show(int on) {
    if (on) {
        g_last_raw = 0;
 g_last_gdi = 0;
        ShowWindow(g_hwnd, 5);
                                      if (ssn_NtUserSetForegroundWindow)            sc_NtUserSetForegroundWindow((u64)g_hwnd);
             InvalidateRect(g_hwnd, 0, 0);
                              UpdateWindow(g_hwnd);
                                     g_visible = 1;
        log_s("  [M] overlay ON  (raw blit -> ");
 log_u64((u64)g_last_raw);
        log_s(", gdi fallback -> ");
 log_u64((u64)g_last_gdi);
 log_s(")\n");
    }
 else {
        ShowWindow(g_hwnd, 0);
                                      g_visible = 0;
        log_s("  [M] overlay OFF\n");
    }
    log_flush();
}
 static const SymEnt NT_LIST[] = {
    {
 "NtCreateFile",             &ssn_NtCreateFile }
,    {
 "NtReadFile",               &ssn_NtReadFile }
,    {
 "NtWriteFile",              &ssn_NtWriteFile }
,    {
 "NtClose",                  &ssn_NtClose }
,    {
 "NtAllocateVirtualMemory",  &ssn_NtAllocateVirtualMemory }
,    {
 "NtDelayExecution",         &ssn_NtDelayExecution }
,    {
 "NtTerminateProcess",       &ssn_NtTerminateProcess }
,}
;
static const SymEnt W32_LIST[] = {
    {
 "NtUserGetDC",                &ssn_NtUserGetDC }
,    {
 "NtUserReleaseDC",            &ssn_NtUserReleaseDC }
,    {
 "NtUserGetAsyncKeyState",     &ssn_NtUserGetAsyncKeyState }
,    {
 "NtGdiStretchDIBitsInternal", &ssn_NtGdiStretchDIBitsInternal }
,    {
 "NtUserShowWindow",           &ssn_NtUserShowWindow }
,    {
 "NtUserPeekMessage",          &ssn_NtUserPeekMessage }
,    {
 "NtUserDispatchMessage",      &ssn_NtUserDispatchMessage }
,    {
 "NtUserDestroyWindow",        &ssn_NtUserDestroyWindow }
,    {
 "NtUserBeginPaint",           &ssn_NtUserBeginPaint }
,    {
 "NtUserEndPaint",             &ssn_NtUserEndPaint }
,    {
 "NtUserInvalidateRect",       &ssn_NtUserInvalidateRect }
,    {
 "NtUserSetWindowsHookEx",     &ssn_NtUserSetWindowsHookEx }
,    {
 "NtUserRegisterRawInputDevices", &ssn_NtUserRegisterRawInputDevices }
,    {
 "NtUserGetRawInputData",      &ssn_NtUserGetRawInputData }
,    {
 "NtUserRegisterHotKey",       &ssn_NtUserRegisterHotKey }
,    {
 "NtUserPostMessage",          &ssn_NtUserPostMessage }
,    {
 "NtUserSetForegroundWindow",  &ssn_NtUserSetForegroundWindow }
,    {
 "NtUserPostThreadMessage",    &ssn_NtUserPostThreadMessage }
,}
;
static int pe_resolve(u8* img, int isfile, const SymEnt* list, int nlist) {
    u32 e, exp_rva, nnames, afunc, aname, aord, k;
    u8 *nt, *opt, *ex;
 u32 ddoff;
    u32 *fnnames;
 u16* ords;
 u32* funcs;
    int i, found = 0;
    u8* p = pe_addr(img, isfile, list[0].name);
        (void)p;
    e = *(u32*)(img + 0x3C);
 nt = img + e;
 opt = nt + 24;
    ddoff = (*(u16*)(nt + 24) == 0x20B) ? 0x70 : 0x60;
    exp_rva = *(u32*)(opt + ddoff);
    if (!exp_rva) return 0;
    ex = ATIMG(img, isfile, exp_rva);
    if (!ex) return 0;
    nnames = *(u32*)(ex + 0x18);
    afunc = *(u32*)(ex + 0x1C);
 aname = *(u32*)(ex + 0x20);
 aord = *(u32*)(ex + 0x24);
    fnnames = (u32*)ATIMG(img, isfile, aname);
    ords    = (u16*)ATIMG(img, isfile, aord);
    funcs   = (u32*)ATIMG(img, isfile, afunc);
    if (!fnnames || !ords || !funcs) return 0;
    for (i = 0;
 i < nlist;
 i++)        for (k = 0;
 k < nnames;
 k++) {
            const char* nm = (const char*)ATIMG(img, isfile, fnnames[k]);
            if (nm && streq(nm, list[i].name)) {
                u8* code = ATIMG(img, isfile, funcs[ords[k]]);
                if (code && code[0] == 0x4C && code[1] == 0x8B && code[2] == 0xD1 && code[3] == 0xB8) {
                    *list[i].target = *(u32*)(code + 4);
                    found++;
                }
                break;
            }
        }
    return found;
}
static ptr load_dll(const char* want) {
    u8* p = pe_addr(find_module("ntdll.dll"), 0, "LdrLoadDll");
    static u16 nmbuf[64];
    USTR nm;
 ptr hmod = 0;
 int i;
    if (!p) return 0;
    for (i = 0;
 i < 63 && want[i];
 i++) nmbuf[i] = (u16)(u8)want[i];
    nmbuf[i] = 0;
    nm.Length = (u16)(i * 2);
 nm.MaximumLength = (u16)(i * 2 + 2);
 nm.Buffer = nmbuf;
    {
 typedef i32 (*PFN)(u16*, u32*, USTR*, ptr*);
      if (((PFN)p)(0, 0, &nm, &hmod) < 0) return 0;
 }
    return hmod;
}
static void log_h(u64 v) {
    char b[20];
 int i = 0, j;
    if (!v) {
 log_c('0');
 return;
 }
    while (v) {
 b[i++] = "0123456789abcdef"[v & 15];
 v >>= 4;
 }
    for (j = i - 1;
 j >= 0;
 j--) log_c(b[j]);
}
static int has_arg(const char* want) {
    USTR cl = *(USTR*)((u8*)params() + 0x70);
        int n = cl.Length / 2, i, o = 0;
    char buf[256];
    for (i = 0;
 i <= n;
 i++) {
        if (i == n || cl.Buffer[i] == ' ') {
            buf[o] = 0;
            if (o && streq(buf, want)) return 1;
            o = 0;
        }
 else if (o < 255) buf[o++] = (char)(u8)cl.Buffer[i];
    }
    return 0;
}
 __declspec(dllimport) u16  RegisterClassExW(const void*);
__declspec(dllimport) ptr  CreateWindowExW(u32, const u16*, const u16*, u32,                                               int, int, int, int, ptr, ptr, ptr, ptr);
__declspec(dllimport) i64  DefWindowProcW(ptr, u32, u64, i64);
__declspec(dllimport) int  GetSystemMetrics(int);
__declspec(dllimport) int  SetProcessDPIAware(void);
__declspec(dllimport) ptr  SetWindowsHookExW(int, ptr, ptr, u32);
__declspec(dllimport) int  StretchDIBits(ptr, int, int, int, int, int, int, int, int,                                             const void*, const void*, u32, u32);
void entry(void) {
    u8* ntdll;
 u8* w32file = 0;
 ptr h;
 u64 got = 0;
    u8* jpg;
 u64 jlen;
    static JPG j;
    int k, mprev = 0;
    u8 wc[80];
 static u16 clsname[] = {
 'D','S','H','o','v','e','r','l','a','y',0 }
;
    static u16 ttl[] = {
 'd','e','a','t','h','g','u','i','.','j','p','g',' ','-',' ',                         'r','a','w',' ','s','y','s','c','a','l','l',0 }
;
    i64 wait = -160000;
        g_stdout = stdout_h();
    ntdll = find_module("ntdll.dll");
    if (!ntdll) sc_NtTerminateProcess((u64)-1, 1);
    pe_resolve(ntdll, 0, NT_LIST, (int)(sizeof NT_LIST / sizeof NT_LIST[0]));
    {
 char nm[40];
 u64 pid = cur_pid();
 int i = 0;
 char d[24];
 int n = 0;
  const char* a = "overlay.";
  while (*a) nm[i++] = *a++;
  if (!pid) d[n++] = '0';
  while (pid) {
 d[n++] = (char)('0' + (pid % 10));
 pid /= 10;
 }
  while (n) nm[i++] = d[--n];
  nm[i++] = '.';
 nm[i++] = 'l';
 nm[i++] = 'o';
 nm[i++] = 'g';
 nm[i] = 0;
  g_log = nt_open(exe_relative(nm), 0x00120116u, 5);
 }
log_s("pid ");
 log_u64(cur_pid());
 log_c('\n');

#define BUILD_STAMP "zero-import overlay r7 (windowless)"
log_s("=== overlay.exe : zero imports, raw syscalls ===\n");
    log_s("build stamp: ");
 log_s(BUILD_STAMP);
 log_c('\n');
    log_s("ntdll from PEB->Ldr: ");
 log_u64((u64)ntdll);
 log_c('\n');
         h = nt_open("C:\\Windows\\System32\\win32u.dll", 0x00120089u, 1);
    if (h) {
        ptr base = 0;
 u64 want = 8u << 20;
        if (sc_NtAllocateVirtualMemory((u64)-1, (u64)&base, 0, (u64)&want, 0x3000, 4) >= 0) w32file = (u8*)base;
        while (w32file && got < (8u << 20)) {
            IOSB io;
 i64 off = 0;
 u32 want = 1u << 20;
            i32 st = (i32)sc_NtReadFile((u64)h, 0, 0, 0, (u64)&io, (u64)(w32file + got), want, (u64)&off, 0);
            if (st < 0 || !io.Information) break;
            got += (u64)io.Information;
            if ((u64)io.Information < want) break;
        }
        sc_NtClose((u64)h);
        if (w32file) pe_resolve(w32file, 1, W32_LIST, (int)(sizeof W32_LIST / sizeof W32_LIST[0]));
    }
    log_s("win32u.dll bytes read: ");
 log_u64(got);
 log_c('\n');
    log_s("win32k ssns: GetDC=");
 log_u64(ssn_NtUserGetDC);
    log_s(" CreateWindowEx=");
 log_u64(ssn_NtUserShowWindow);
    log_s(" StretchDIBitsInternal=");
 log_u64(ssn_NtGdiStretchDIBitsInternal);
    log_s(" BeginPaint=");
 log_u64(ssn_NtUserBeginPaint);
 log_c('\n');
    log_flush();
         log_s("LdrLoadDll(user32.dll) -> ");
 log_u64((u64)load_dll("user32.dll"));
 log_c('\n');
    load_dll("gdi32.dll");
    {
 u8* ub = find_module("user32.dll");
      g_regclass   = pe_addr(ub, 0, "RegisterClassExW");
      g_createwin  = pe_addr(ub, 0, "CreateWindowExW");
      g_getmetrics = pe_addr(ub, 0, "GetSystemMetrics");
      g_setdpiaware= pe_addr(ub, 0, "SetProcessDPIAware");
      g_sethook    = pe_addr(ub, 0, "SetWindowsHookExW");
      g_callnexthook = pe_addr(ub, 0, "CallNextHookEx");
      g_defwndproc = pe_addr(ub, 0, "DefWindowProcW");
             g_regclass    = (u8*)&RegisterClassExW;
      g_createwin   = (u8*)&CreateWindowExW;
      g_defwndproc  = (u8*)&DefWindowProcW;
      g_getmetrics  = (u8*)&GetSystemMetrics;
      g_setdpiaware = (u8*)&SetProcessDPIAware;
      g_sethook     = (u8*)&SetWindowsHookExW;
      g_gdi_sd      = (u8*)&StretchDIBits;
      g_gdi_sd     = pe_addr(find_module("gdi32.dll"), 0, "StretchDIBits");
      log_s("plumbing (by address, not imported): RegisterClassExW=");
 log_u64((u64)g_regclass);
      log_s(" CreateWindowExW=");
 log_u64((u64)g_createwin);
      log_s(" GetSystemMetrics=");
 log_u64((u64)g_getmetrics);
      log_s(" SetWindowsHookExW=");
 log_u64((u64)g_sethook);
      log_s(" DefWindowProcW=");
 log_u64((u64)g_defwndproc);
      log_s(" gdi32!StretchDIBits=");
 log_u64((u64)g_gdi_sd);
 log_c('\n');
 log_flush();
 }
         arena_init((u64)192 << 20);
    idct_init();

    { extern const unsigned char _binary_img_jpg_start[];
      extern const unsigned char _binary_img_jpg_end[];
      jpg  = (u8*)_binary_img_jpg_start;
      jlen = (u64)(_binary_img_jpg_end - _binary_img_jpg_start); }
    log_s("jpeg bytes: ");
 log_u64(jlen);
 log_c('\n');
    if (!jlen) {
 log_s("cannot read the jpeg\n");
 log_flush();
 sc_NtTerminateProcess((u64)-1, 4);
 }
    if (!jpeg_decode(&j, jpg, jlen)) {
 log_s("decode failed\n");
 log_flush();
 sc_NtTerminateProcess((u64)-1, 5);
 }
    log_s("decoded: ");
 log_u64((u64)j.width);
 log_c('x');
 log_u64((u64)j.height);
    log_s("  comps=");
 log_u64((u64)j.ncomp);
    log_s("  sampling=");
    for (k = 0;
 k < j.ncomp;
 k++) {
 log_u64((u64)j.comp[k].hs);
 log_c('x');
 log_u64((u64)j.comp[k].vs);
 log_c(' ');
 }
    log_c('\n');
 log_flush();
    g_w = j.width;
 g_h = j.height;
    if (has_arg("--dump")) {
      {
 u64 plen = 32 + (u64)g_w * g_h * 3;
 u8* ppm = (u8*)arena_alloc(plen, 64);
      char hb[64];
 int hn = 0;
 u64 o;
 int q;
      const char* a = "P6\n";
 while (*a) hb[hn++] = *a++;
      {
 u64 v = (u64)g_w;
 char t[12];
 int tn = 0;
 while (v) {
 t[tn++] = (char)('0' + v % 10);
 v /= 10;
 }
        while (tn) hb[hn++] = t[--tn];
 }
      hb[hn++] = ' ';
      {
 u64 v = (u64)g_h;
 char t[12];
 int tn = 0;
 while (v) {
 t[tn++] = (char)('0' + v % 10);
 v /= 10;
 }
        while (tn) hb[hn++] = t[--tn];
 }
      hb[hn++] = '\n';
 hb[hn++] = '2';
 hb[hn++] = '5';
 hb[hn++] = '5';
 hb[hn++] = '\n';
      memcpy(ppm, hb, (u64)hn);
 o = (u64)hn;
      for (q = 0;
 q < g_w * g_h;
 q++) {
 u32 c = j.rgb[q];
          ppm[o++] = (u8)(c >> 16);
 ppm[o++] = (u8)(c >> 8);
 ppm[o++] = (u8)c;
 }
      nt_write_all(exe_relative("decoded.ppm"), ppm, o);
      log_s("decoded.ppm: ");
 log_u64(o);
 log_s(" bytes\n");
 }
         {
 int c2;
      for (c2 = 0;
 c2 < j.ncomp && c2 < 3;
 c2++) {
          Comp* cc = &j.comp[c2];
          u64 pw = (u64)cc->bw * 8, ph = (u64)cc->bh * 8, len = 32 + pw * ph, o2;
          u8* pg = (u8*)arena_alloc(len, 64);
          char hb[64];
 int hn = 0;
 char nm[64];
 int q2 = 0;
          const char* a = "P5\n";
 const char* base = "plane";
          while (*a) hb[hn++] = *a++;
          {
 u64 v = pw;
 char t[12];
 int tn = 0;
 while (v) {
 t[tn++] = (char)('0' + v % 10);
 v /= 10;
 }
            while (tn) hb[hn++] = t[--tn];
 }
          hb[hn++] = ' ';
          {
 u64 v = ph;
 char t[12];
 int tn = 0;
 while (v) {
 t[tn++] = (char)('0' + v % 10);
 v /= 10;
 }
            while (tn) hb[hn++] = t[--tn];
 }
          hb[hn++] = '\n';
 hb[hn++] = '2';
 hb[hn++] = '5';
 hb[hn++] = '5';
 hb[hn++] = '\n';
          memcpy(pg, hb, (u64)hn);
 o2 = (u64)hn;
          memcpy(pg + o2, cc->plane, pw * ph);
 o2 += pw * ph;
          while (*base) nm[q2++] = *base++;
          nm[q2++] = (char)('0' + c2);
 nm[q2++] = '.';
 nm[q2++] = 'p';
 nm[q2++] = 'g';
 nm[q2++] = 'm';
          nm[q2] = 0;
          nt_write_all(exe_relative(nm + 0), pg, o2);
          log_s("plane");
 log_c((char)('0' + c2));
 log_s(" : ");
 log_u64(o2);
 log_s(" bytes\n");
      }
 }
 }
         g_pix = (u32*)arena_alloc((u64)g_w * g_h * 4, 64);
    for (k = 0;
 k < g_w * g_h;
 k++) g_pix[k] = j.rgb[k];
    memset(&g_bmi, 0, sizeof g_bmi);
    g_bmi.h.biSize = 40;
 g_bmi.h.biWidth = g_w;
 g_bmi.h.biHeight = -g_h;
    g_bmi.h.biPlanes = 1;
 g_bmi.h.biBitCount = 32;
 g_bmi.h.biCompression = 0;
              if (FindWindowW(clsname, 0)) return;
         memset(wc, 0, sizeof wc);
    *(u32*)(wc + 0)  = 80;
    *(u32*)(wc + 4)  = 0x0003;
    *(u64*)(wc + 8)  = (u64)&wnd_proc;
    *(u64*)(wc + 24) = (u64)(*(u64*)((u8*)peb() + 0x10));
        *(u64*)(wc + 64) = (u64)clsname;
    if (g_regclass) {
 typedef u16 (*PFN_REG)(const u8*);
 ((PFN_REG)g_regclass)(wc);
 }
    {
 int sw = 1920, sh = 1080;
      if (g_getmetrics) {
          typedef int (*PFN_GM)(int);
          log_s("metrics before DPI awareness: ");
 log_u64((u64)((PFN_GM)g_getmetrics)(0));
          log_c('x');
 log_u64((u64)((PFN_GM)g_getmetrics)(1));
 log_c('\n');
 log_flush();
                     if (g_setdpiaware) {
 typedef int (*PFN_DPIA)(void);
 ((PFN_DPIA)g_setdpiaware)();
 }
          sw = ((PFN_GM)g_getmetrics)(0);
 sh = ((PFN_GM)g_getmetrics)(1);
          log_s("metrics after  DPI awareness: ");
 log_u64((u64)sw);
          log_c('x');
 log_u64((u64)sh);
          log_s("   (SM_CXVIRTUALSCREEN=");
 log_u64((u64)((PFN_GM)g_getmetrics)(78));
          log_c('x');
 log_u64((u64)((PFN_GM)g_getmetrics)(79));
 log_s(")\n");
 log_flush();
      }
             {
 float sx = (float)sw / (float)g_w, sy = (float)sh / (float)g_h;
        float s = sx < sy ? sx : sy;
        g_dw = (int)((float)g_w * s);
 g_dh = (int)((float)g_h * s);
        g_dx = (sw - g_dw) / 2;
       g_dy = (sh - g_dh) / 2;
 }
             if (g_createwin) {
          typedef ptr (*PFN_CW)(u32, u16*, u16*, u32, int, int, int, int, ptr, ptr, ptr, ptr);
          g_hwnd = ((PFN_CW)g_createwin)(0x00000008u, clsname, ttl, 0x80000000u  ,                                         0, 0, sw, sh, 0, 0, (ptr)(*(u64*)((u8*)peb() + 0x10)), 0);
      }
      log_s("screen ");
 log_u64((u64)sw);
 log_c('x');
 log_u64((u64)sh);
      log_s("  window=");
 log_u64((u64)g_hwnd);
      log_s("  image drawn at ");
 log_u64((u64)g_dx);
 log_c(',');
 log_u64((u64)g_dy);
      log_s(" size ");
 log_u64((u64)g_dw);
 log_c('x');
 log_u64((u64)g_dh);
 log_c('\n');
 log_flush();
 }
              {
 ptr hk = SetWindowsHookExW(13  , (ptr)&hook_proc,                                 (ptr)(*(u64*)((u8*)peb() + 0x10)), 0);
      log_s("SetWindowsHookExW(WH_KEYBOARD_LL) -> ");
 log_u64((u64)hk);
      log_s("  err=");
 log_u64((u64)GetLastError());
 log_c('\n');
 log_flush();
 }
         {
 struct {
 u16 page, usage;
 u32 flags;
 ptr hwnd;
 }
 rid;
      rid.page = 0x01;
 rid.usage = 0x06;
                 rid.flags = 0x00000100;
                            rid.hwnd = g_hwnd;
      i64 r = (i64)RegisterRawInputDevices(&rid, 1, (u32)sizeof rid);
      log_s("RegisterRawInputDevices(RIDEV_INPUTSINK) -> ");
 log_u64((u64)r);
      log_s("  err=");
 log_u64((u64)GetLastError());
 log_c('\n');
 log_flush();
 }
         {
        int r1, r2;
 u32 e1;
        SetLastError(0);
                 r1 = 1;
 e1 = 0;
        SetLastError(0);
        r2 = RegisterHotKey(g_hwnd, 2, 0x0002u | 0x0001u, 0x51);
             log_s("M hotkey: NOT registered (on purpose, see comment) -> ");
 log_u64((u64)(u32)r1);
        log_s("  err=");
 log_u64((u64)e1);
        log_s("   Ctrl+Alt+Q -> ");
 log_u64((u64)(u32)r2);
        log_s("  err=");
 log_u64((u64)GetLastError());
 log_c('\n');
        if (!r1) {
            log_s("  !!! M hotkey NOT registered: another instance owns it.\n");
            log_s("  !!! Close every other overlay.exe and start again.\n");
            log_flush();
            {
 static u16 t1[] = {
'o','v','e','r','l','a','y',0}
;
              static u16 t2[] = {
'A','n','o','t','h','e','r',' ','o','v','e','r','l','a','y','.',                                 'e','x','e',' ','i','s',' ','a','l','r','e','a','d','y',' ',                                 'r','u','n','n','i','n','g',' ','a','n','d',' ','h','o','l','d','s',                                 ' ','t','h','e',' ','M',' ','k','e','y','.','\n','\n',                                 'C','l','o','s','e',' ','i','t',' ','i','n',' ','T','a','s','k',' ',                                 'M','a','n','a','g','e','r',' ','a','n','d',' ','s','t','a','r','t',                                 ' ','a','g','a','i','n','.',0}
;
              MessageBoxW(0, t2, t1, 0x00000030u);
 }
        }
 else {
            log_s("  (m is captured by win32k while this runs; Ctrl+Alt+Q quits)\n");
        }
        log_flush();
    }
    log_s("READY: press M to splatter, M again to remove, ESC to quit\n");
 log_flush();
    if (has_arg("--show")) {
                    log_s("[startup] --show branch taken, holding 20s\n");
 log_flush();
        i64 b = -200000000;
 overlay_show(1);
 sc_NtDelayExecution(0, (u64)&b);
 overlay_show(0);
    }
    log_s("READY: press M to splatter, M again to remove, ESC to quit\n");
         if (ssn_NtUserPostMessage) {
        i64 pr = sc_NtUserPostMessage((u64)g_hwnd, 0x0400  , 0x1234, 0);
        log_s("self test NtUserPostMessage(window) -> ");
 log_u64((u64)pr);
        log_s("  err=");
 log_u64((u64)last_err());
 log_c('\n');
    }
         if (ssn_NtUserPostThreadMessage) {
        u64 tid;
 __asm__ volatile ("movq %%gs:0x48, %0" : "=r"(tid));
            i64 pr = sc_NtUserPostThreadMessage(tid, 0x0401  , 0x4321, 0);
        log_s("self test NtUserPostThreadMessage(thread ") ;
 log_u64(tid);
        log_s(") -> ");
 log_u64((u64)pr);
        log_s("  err=");
 log_u64((u64)last_err());
 log_c('\n');
    }
    log_flush();
         {
 u64 t0 = GetTickCount64(), last_log = 0;
      log_s("running: shown immediately for 600s.  Ctrl+Alt+Q quits.\n");
      log_flush();
      for (;
;
) {
        MSG msg;
 int n = 0;
        while (n++ < 256 && PeekMessageW(&msg, 0, 0, 0, 1)) {
                       g_nmsg++;
 g_lastmsg = msg.message;
            if (msg.message == 0x0012) {
 g_quit = 1;
 break;
 }
                       if (msg.message == 0x0312) {
                                                g_nhot++;
                if ((int)msg.wParam == 2) {
 g_quit = 1;
 break;
 }
                        continue;
            }
            DispatchMessageW(&msg);
        }
        if (g_quit) break;
        {
 u64 el = GetTickCount64() - t0;
          u64 ph = el / 1000ULL;
                                  int want = (el < 600000ULL) ? 1 : 0;
          if (want != g_visible) {
              log_s(want ? "  [timer] show, 600 s\n" : "  [timer] hide, exiting\n");
              log_flush();
              overlay_show(want);
              if (!want) break;
          }

          if (g_visible) { InvalidateRect(g_hwnd, 0, 0); UpdateWindow(g_hwnd); }
          if (el - last_log >= 10000ULL) {
              last_log = el;
              log_s("  [hb] up=");
 log_u64(el / 1000ULL);
              log_s("s phase=");
 log_u64(ph / 1000ULL);
              log_s("s vis=");
 log_u64((u64)g_visible);
              log_s("/");
 log_u64((u64)(IsWindowVisible(g_hwnd) ? 1 : 0));
              log_s(" msgs=");
 log_u64((u64)g_nmsg);
 log_c('\n');
 log_flush();
          }
 }
        sc_NtDelayExecution(0, (u64)&wait);
      }
 }
    log_s("last raw blit return = ");
 log_u64((u64)g_last_raw);
    log_s("   last gdi fallback return = ");
 log_u64((u64)g_last_gdi);
    log_s("  (image height = ");
 log_u64((u64)g_h);
 log_s(" scan lines)\n");
    log_s("bye\n");
 log_flush();
    if (g_hwnd) sc_NtUserDestroyWindow((u64)g_hwnd);
    sc_NtTerminateProcess((u64)-1, 0);
}

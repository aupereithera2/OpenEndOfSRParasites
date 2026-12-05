#ifndef TRANSCEN_DEATH_OVERLAY_H
#define TRANSCEN_DEATH_OVERLAY_H

#include <windows.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <wchar.h>
#include "death_overlay_image.h"

typedef ATOM (WINAPI *tdo_register_class_ex_w_fn)(const WNDCLASSEXW *);
typedef HWND (WINAPI *tdo_create_window_ex_w_fn)(DWORD, LPCWSTR, LPCWSTR, DWORD, int, int, int, int, HWND, HMENU, HINSTANCE, LPVOID);
typedef BOOL (WINAPI *tdo_destroy_window_fn)(HWND);
typedef LRESULT (WINAPI *tdo_def_window_proc_w_fn)(HWND, UINT, WPARAM, LPARAM);
typedef BOOL (WINAPI *tdo_show_window_fn)(HWND, int);
typedef BOOL (WINAPI *tdo_set_window_pos_fn)(HWND, HWND, int, int, int, int, UINT);
typedef BOOL (WINAPI *tdo_get_client_rect_fn)(HWND, LPRECT);
typedef BOOL (WINAPI *tdo_get_window_rect_fn)(HWND, LPRECT);
typedef BOOL (WINAPI *tdo_client_to_screen_fn)(HWND, LPPOINT);
typedef BOOL (WINAPI *tdo_is_window_fn)(HWND);
typedef BOOL (WINAPI *tdo_is_window_visible_fn)(HWND);
typedef BOOL (WINAPI *tdo_is_iconic_fn)(HWND);
typedef HWND (WINAPI *tdo_get_foreground_window_fn)(void);
typedef HWND (WINAPI *tdo_get_window_fn)(HWND, UINT);
typedef DWORD (WINAPI *tdo_get_window_thread_pid_fn)(HWND, LPDWORD);
typedef int (WINAPI *tdo_get_class_name_w_fn)(HWND, LPWSTR, int);
typedef BOOL (WINAPI *tdo_enum_windows_fn)(WNDENUMPROC, LPARAM);
typedef HDC (WINAPI *tdo_begin_paint_fn)(HWND, LPPAINTSTRUCT);
typedef BOOL (WINAPI *tdo_end_paint_fn)(HWND, const PAINTSTRUCT *);
typedef BOOL (WINAPI *tdo_invalidate_rect_fn)(HWND, const RECT *, BOOL);
typedef BOOL (WINAPI *tdo_update_window_fn)(HWND);
typedef BOOL (WINAPI *tdo_peek_message_w_fn)(LPMSG, HWND, UINT, UINT, UINT);
typedef LRESULT (WINAPI *tdo_dispatch_message_w_fn)(const MSG *);
typedef DWORD (WINAPI *tdo_msg_wait_fn)(DWORD, const HANDLE *, BOOL, DWORD, DWORD);
typedef BOOL (WINAPI *tdo_register_hot_key_fn)(HWND, int, UINT, UINT);
typedef BOOL (WINAPI *tdo_unregister_hot_key_fn)(HWND, int);
typedef HCURSOR (WINAPI *tdo_load_cursor_w_fn)(HINSTANCE, LPCWSTR);
typedef BOOL (WINAPI *tdo_attach_thread_input_fn)(DWORD, DWORD, BOOL);
typedef BOOL (WINAPI *tdo_clip_cursor_fn)(const RECT *);
typedef HCURSOR (WINAPI *tdo_set_cursor_fn)(HCURSOR);
typedef int (WINAPI *tdo_show_cursor_fn)(BOOL);
typedef BOOL (WINAPI *tdo_set_cursor_pos_fn)(int, int);
typedef int (WINAPI *tdo_get_system_metrics_fn)(int);

typedef int (WINAPI *tdo_stretch_dibits_fn)(HDC, int, int, int, int, int, int, int, int, const VOID *, const BITMAPINFO *, UINT, DWORD);
typedef int (WINAPI *tdo_set_stretch_blt_mode_fn)(HDC, int);
typedef BOOL (WINAPI *tdo_set_brush_org_ex_fn)(HDC, int, int, LPPOINT);
typedef HDC (WINAPI *tdo_create_compatible_dc_fn)(HDC);
typedef BOOL (WINAPI *tdo_delete_dc_fn)(HDC);
typedef HBITMAP (WINAPI *tdo_create_dib_section_fn)(HDC, const BITMAPINFO *, UINT, VOID **, HANDLE, DWORD);
typedef HGDIOBJ (WINAPI *tdo_select_object_fn)(HDC, HGDIOBJ);
typedef BOOL (WINAPI *tdo_delete_object_fn)(HGDIOBJ);
typedef BOOL (WINAPI *tdo_bit_blt_fn)(HDC, int, int, int, int, HDC, int, int, DWORD);

typedef struct {
    int ready;
    tdo_register_class_ex_w_fn RegisterClassExW;
    tdo_create_window_ex_w_fn CreateWindowExW;
    tdo_destroy_window_fn DestroyWindow;
    tdo_def_window_proc_w_fn DefWindowProcW;
    tdo_show_window_fn ShowWindow;
    tdo_set_window_pos_fn SetWindowPos;
    tdo_get_client_rect_fn GetClientRect;
    tdo_get_window_rect_fn GetWindowRect;
    tdo_client_to_screen_fn ClientToScreen;
    tdo_is_window_fn IsWindow;
    tdo_is_window_visible_fn IsWindowVisible;
    tdo_is_iconic_fn IsIconic;
    tdo_get_foreground_window_fn GetForegroundWindow;
    tdo_get_window_fn GetWindow;
    tdo_get_window_thread_pid_fn GetWindowThreadProcessId;
    tdo_get_class_name_w_fn GetClassNameW;
    tdo_enum_windows_fn EnumWindows;
    tdo_begin_paint_fn BeginPaint;
    tdo_end_paint_fn EndPaint;
    tdo_invalidate_rect_fn InvalidateRect;
    tdo_update_window_fn UpdateWindow;
    tdo_peek_message_w_fn PeekMessageW;
    tdo_dispatch_message_w_fn DispatchMessageW;
    tdo_msg_wait_fn MsgWaitForMultipleObjects;
    tdo_register_hot_key_fn RegisterHotKey;
    tdo_unregister_hot_key_fn UnregisterHotKey;
    tdo_load_cursor_w_fn LoadCursorW;
    tdo_attach_thread_input_fn AttachThreadInput;
    tdo_clip_cursor_fn NtUserClipCursor;
    tdo_set_cursor_fn NtUserSetCursor;
    tdo_show_cursor_fn NtUserShowCursor;
    tdo_set_cursor_pos_fn NtUserSetCursorPos;
    tdo_get_system_metrics_fn GetSystemMetrics;

    tdo_stretch_dibits_fn StretchDIBits;
    tdo_set_stretch_blt_mode_fn SetStretchBltMode;
    tdo_set_brush_org_ex_fn SetBrushOrgEx;
    tdo_create_compatible_dc_fn CreateCompatibleDC;
    tdo_delete_dc_fn DeleteDC;
    tdo_create_dib_section_fn CreateDIBSection;
    tdo_select_object_fn SelectObject;
    tdo_delete_object_fn DeleteObject;
    tdo_bit_blt_fn BitBlt;
} tdo_api_table;

static tdo_api_table tdo_api;
static volatile LONG tdo_api_ready;
static SRWLOCK tdo_init_lock = SRWLOCK_INIT;
static volatile LONG tdo_active;
static volatile LONG tdo_thread_started;
static void *volatile tdo_target_hwnd;
static void *volatile tdo_overlay_hwnd_shared;
static HANDLE tdo_wake_event;

static HWND tdo_overlay_hwnd;
static int tdo_overlay_visible;
static uint32_t *tdo_src_pixels;
static int tdo_src_width;
static int tdo_src_height;
static BITMAPINFO tdo_src_bmi;

static HDC tdo_scaled_dc;
static HBITMAP tdo_scaled_bmp;
static HGDIOBJ tdo_scaled_old_bmp;
static void *tdo_scaled_bits;
static int tdo_scaled_width;
static int tdo_scaled_height;

static const WCHAR tdo_window_class[] = L"TranscenDeathOverlay";

static int tdo_resolve_api(void) {
    if (InterlockedCompareExchange(&tdo_api_ready, 0, 0)) return 1;
    AcquireSRWLockExclusive(&tdo_init_lock);
    if (tdo_api_ready) {
        ReleaseSRWLockExclusive(&tdo_init_lock);
        return 1;
    }
    int resolved = 0;
    HMODULE user = GetModuleHandleW(L"user32.dll");
    if (!user) user = LoadLibraryExW(L"user32.dll", NULL, LOAD_LIBRARY_SEARCH_SYSTEM32);
    HMODULE gdi = GetModuleHandleW(L"gdi32.dll");
    if (!gdi) gdi = LoadLibraryExW(L"gdi32.dll", NULL, LOAD_LIBRARY_SEARCH_SYSTEM32);
    if (!user || !gdi) goto done;

#define TDO_LOAD_U(name, type) do { \
    tdo_api.name = (type)(void *)GetProcAddress(user, #name); \
    if (!tdo_api.name) goto done; \
} while (0)
#define TDO_LOAD_G(name, type) do { \
    tdo_api.name = (type)(void *)GetProcAddress(gdi, #name); \
    if (!tdo_api.name) goto done; \
} while (0)

    TDO_LOAD_U(RegisterClassExW, tdo_register_class_ex_w_fn);
    TDO_LOAD_U(CreateWindowExW, tdo_create_window_ex_w_fn);
    TDO_LOAD_U(DestroyWindow, tdo_destroy_window_fn);
    TDO_LOAD_U(DefWindowProcW, tdo_def_window_proc_w_fn);
    TDO_LOAD_U(ShowWindow, tdo_show_window_fn);
    TDO_LOAD_U(SetWindowPos, tdo_set_window_pos_fn);
    TDO_LOAD_U(GetClientRect, tdo_get_client_rect_fn);
    TDO_LOAD_U(GetWindowRect, tdo_get_window_rect_fn);
    TDO_LOAD_U(ClientToScreen, tdo_client_to_screen_fn);
    TDO_LOAD_U(IsWindow, tdo_is_window_fn);
    TDO_LOAD_U(IsWindowVisible, tdo_is_window_visible_fn);
    TDO_LOAD_U(IsIconic, tdo_is_iconic_fn);
    TDO_LOAD_U(GetForegroundWindow, tdo_get_foreground_window_fn);
    TDO_LOAD_U(GetWindow, tdo_get_window_fn);
    TDO_LOAD_U(GetWindowThreadProcessId, tdo_get_window_thread_pid_fn);
    TDO_LOAD_U(GetClassNameW, tdo_get_class_name_w_fn);
    TDO_LOAD_U(EnumWindows, tdo_enum_windows_fn);
    TDO_LOAD_U(BeginPaint, tdo_begin_paint_fn);
    TDO_LOAD_U(EndPaint, tdo_end_paint_fn);
    TDO_LOAD_U(InvalidateRect, tdo_invalidate_rect_fn);
    TDO_LOAD_U(UpdateWindow, tdo_update_window_fn);
    TDO_LOAD_U(PeekMessageW, tdo_peek_message_w_fn);
    TDO_LOAD_U(DispatchMessageW, tdo_dispatch_message_w_fn);
    TDO_LOAD_U(MsgWaitForMultipleObjects, tdo_msg_wait_fn);
    TDO_LOAD_U(RegisterHotKey, tdo_register_hot_key_fn);
    TDO_LOAD_U(UnregisterHotKey, tdo_unregister_hot_key_fn);
    TDO_LOAD_U(LoadCursorW, tdo_load_cursor_w_fn);
    TDO_LOAD_U(AttachThreadInput, tdo_attach_thread_input_fn);
    TDO_LOAD_U(GetSystemMetrics, tdo_get_system_metrics_fn);

    HMODULE win32u = GetModuleHandleW(L"win32u.dll");
    if (!win32u) win32u = LoadLibraryExW(L"win32u.dll", NULL, LOAD_LIBRARY_SEARCH_SYSTEM32);
    tdo_api.NtUserClipCursor = win32u ? (tdo_clip_cursor_fn)(void *)GetProcAddress(win32u, "NtUserClipCursor") : NULL;
    if (!tdo_api.NtUserClipCursor) tdo_api.NtUserClipCursor = (tdo_clip_cursor_fn)(void *)GetProcAddress(user, "ClipCursor");
    tdo_api.NtUserSetCursor = win32u ? (tdo_set_cursor_fn)(void *)GetProcAddress(win32u, "NtUserSetCursor") : NULL;
    if (!tdo_api.NtUserSetCursor) tdo_api.NtUserSetCursor = (tdo_set_cursor_fn)(void *)GetProcAddress(user, "SetCursor");
    tdo_api.NtUserShowCursor = win32u ? (tdo_show_cursor_fn)(void *)GetProcAddress(win32u, "NtUserShowCursor") : NULL;
    if (!tdo_api.NtUserShowCursor) tdo_api.NtUserShowCursor = (tdo_show_cursor_fn)(void *)GetProcAddress(user, "ShowCursor");
    tdo_api.NtUserSetCursorPos = win32u ? (tdo_set_cursor_pos_fn)(void *)GetProcAddress(win32u, "NtUserSetCursorPos") : NULL;
    if (!tdo_api.NtUserSetCursorPos) tdo_api.NtUserSetCursorPos = (tdo_set_cursor_pos_fn)(void *)GetProcAddress(user, "SetCursorPos");

    TDO_LOAD_G(StretchDIBits, tdo_stretch_dibits_fn);
    TDO_LOAD_G(SetStretchBltMode, tdo_set_stretch_blt_mode_fn);
    TDO_LOAD_G(SetBrushOrgEx, tdo_set_brush_org_ex_fn);
    TDO_LOAD_G(CreateCompatibleDC, tdo_create_compatible_dc_fn);
    TDO_LOAD_G(DeleteDC, tdo_delete_dc_fn);
    TDO_LOAD_G(CreateDIBSection, tdo_create_dib_section_fn);
    TDO_LOAD_G(SelectObject, tdo_select_object_fn);
    TDO_LOAD_G(DeleteObject, tdo_delete_object_fn);
    TDO_LOAD_G(BitBlt, tdo_bit_blt_fn);

#undef TDO_LOAD_U
#undef TDO_LOAD_G
    tdo_api.ready = 1;
    InterlockedExchange(&tdo_api_ready, 1);
    resolved = 1;
done:
    ReleaseSRWLockExclusive(&tdo_init_lock);
    return resolved;
}

static const uint8_t tdo_zig[64] = {
     0,  1,  8, 16,  9,  2,  3, 10,
    17, 24, 32, 25, 18, 11,  4,  5,
    12, 19, 26, 33, 40, 48, 41, 34,
    27, 20, 13,  6,  7, 14, 21, 28,
    35, 42, 49, 56, 57, 50, 43, 36,
    29, 22, 15, 23, 30, 37, 44, 51,
    58, 59, 52, 45, 38, 31, 39, 46,
    53, 60, 61, 54, 47, 55, 62, 63
};

static float tdo_cosf(float x) {
    const float pi = 3.14159265358979f;
    float k = x * (1.0f / (2.0f * pi));
    int ki = (int)(k + (k >= 0.0f ? 0.5f : -0.5f));
    float s = 1.0f;
    x -= (float)ki * (2.0f * pi);
    if (x > pi * 0.5f) { x = pi - x; s = -1.0f; }
    else if (x < -pi * 0.5f) { x = -pi - x; s = -1.0f; }
    float x2 = x * x;
    return s * (1.0f + x2 * (-5.0e-1f + x2 * (4.1666667e-2f + x2 * (-1.3888889e-3f +
           x2 * (2.4801587e-5f + x2 * (-2.7557319e-7f))))));
}

typedef struct {
    const uint8_t *p;
    const uint8_t *end;
    uint32_t buf;
    int cnt;
    int hit;
} tdo_bitreader;

static void tdo_br_fill(tdo_bitreader *b) {
    while (b->cnt <= 24) {
        uint32_t v = 0;
        if (b->p < b->end) {
            v = *b->p++;
            if (v == 0xFF) {
                if (b->p < b->end && *b->p == 0x00) {
                    b->p++;
                } else {
                    b->p--;
                    b->hit = 1;
                    v = 0;
                }
            }
        } else {
            b->hit = 1;
        }
        b->buf = (b->buf << 8) | v;
        b->cnt += 8;
    }
}

static int tdo_br_bits(tdo_bitreader *b, int n) {
    if (n <= 0) return 0;
    if (b->cnt < n) tdo_br_fill(b);
    b->cnt -= n;
    return (int)((b->buf >> b->cnt) & ((1u << n) - 1u));
}

static int tdo_br_extend(tdo_bitreader *b, int n) {
    if (n <= 0) return 0;
    int v = tdo_br_bits(b, n);
    if (v < (1 << (n - 1))) v += 1 - (1 << n);
    return v;
}

typedef struct {
    uint8_t bits[17];
    uint8_t vals[256];
    int mincode[17];
    int maxcode[18];
    int valptr[17];
} tdo_huff;

static void tdo_huff_build(tdo_huff *h) {
    int huffcode[257], huffsize[257];
    int p = 0;
    for (int l = 1; l <= 16; l++) {
        for (int i = 0; i < h->bits[l] && p < 256; i++) huffsize[p++] = l;
    }
    huffsize[p] = 0;
    p = 0;
    int si = huffsize[0], code = 0;
    while (huffsize[p]) {
        while (huffsize[p] == si) huffcode[p++] = code++;
        code <<= 1;
        si++;
    }
    p = 0;
    for (int l = 1; l <= 16; l++) {
        if (h->bits[l]) {
            h->valptr[l] = p;
            h->mincode[l] = huffcode[p];
            p += h->bits[l];
            h->maxcode[l] = huffcode[p - 1];
        } else {
            h->maxcode[l] = -1;
        }
    }
    h->maxcode[17] = 0x0FFFFFFF;
}

static int tdo_huff_decode(tdo_bitreader *br, const tdo_huff *h) {
    int code = tdo_br_bits(br, 1), len = 1;
    while (code > h->maxcode[len]) {
        code = (code << 1) | tdo_br_bits(br, 1);
        if (++len > 16) return 0;
    }
    int idx = h->valptr[len] + code - h->mincode[len];
    if (idx < 0 || idx >= 256) return 0;
    return h->vals[idx];
}

typedef struct {
    int id, hs, vs, tq, td, ta, bw, bh;
    uint8_t *plane;
} tdo_comp;

typedef struct {
    int width, height, ncomp, hmax, vmax;
    uint16_t qt[4][64];
    tdo_huff hdc[4], hac[4];
    tdo_comp comp[4];
    float ct[8][8];
} tdo_jpeg_state;

static void tdo_idct8x8(const float ct[8][8], const short *in, float *out) {
    float tmp[64];
    for (int y = 0; y < 8; y++) {
        for (int x = 0; x < 8; x++) {
            float s = 0.0f;
            for (int u = 0; u < 8; u++) {
                float cu = (u == 0) ? 0.70710678f : 1.0f;
                s += cu * (float)in[y * 8 + u] * ct[x][u];
            }
            tmp[y * 8 + x] = s * 0.5f;
        }
    }
    for (int x = 0; x < 8; x++) {
        for (int y = 0; y < 8; y++) {
            float s = 0.0f;
            for (int v = 0; v < 8; v++) {
                float cv = (v == 0) ? 0.70710678f : 1.0f;
                s += cv * tmp[v * 8 + x] * ct[y][v];
            }
            out[y * 8 + x] = s * 0.5f;
        }
    }
}

static int tdo_decode_embedded_image(void) {
    if (tdo_src_pixels) return 1;
    const uint8_t *d = transcen_death_image_jpg;
    size_t n = sizeof(transcen_death_image_jpg);
    if (n < 4 || d[0] != 0xFF || d[1] != 0xD8) return 0;

    tdo_jpeg_state *j = (tdo_jpeg_state *)HeapAlloc(GetProcessHeap(), HEAP_ZERO_MEMORY, sizeof(*j));
    if (!j) return 0;
    for (int x = 0; x < 8; x++) {
        for (int u = 0; u < 8; u++) {
            j->ct[x][u] = tdo_cosf((float)((2 * x + 1) * u) * (3.14159265358979f / 16.0f));
        }
    }

    int ok = 0;
    size_t i = 2;
    const uint8_t *scan = NULL;
    size_t scanlen = 0;

    while (i + 3 < n) {
        if (d[i] != 0xFF) { i++; continue; }
        uint32_t marker = d[i + 1];
        if (marker == 0xFF) { i++; continue; }
        if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) { i += 2; continue; }
        if (marker == 0xD9) break;
        uint32_t len = ((uint32_t)d[i + 2] << 8) | d[i + 3];
        if (len < 2 || i + 2 + len > n) goto cleanup;
        const uint8_t *s = d + i + 4;
        uint32_t sl = len - 2;

        if (marker == 0xDB) {
            uint32_t p = 0;
            while (p < sl) {
                int pq = s[p] >> 4, tq = s[p] & 15;
                p++;
                if (tq >= 4) goto cleanup;
                for (int k = 0; k < 64; k++) {
                    if (pq) {
                        if (p + 2 > sl) goto cleanup;
                        j->qt[tq][k] = (uint16_t)(((uint16_t)s[p] << 8) | s[p + 1]);
                        p += 2;
                    } else {
                        if (p + 1 > sl) goto cleanup;
                        j->qt[tq][k] = s[p++];
                    }
                }
            }
        } else if (marker == 0xC4) {
            uint32_t p = 0;
            while (p < sl) {
                if (p + 17 > sl) goto cleanup;
                int tc = s[p] >> 4, th = s[p] & 15;
                p++;
                if (th >= 4) goto cleanup;
                tdo_huff *h = tc ? &j->hac[th] : &j->hdc[th];
                int total = 0;
                for (int t = 1; t <= 16; t++) {
                    h->bits[t] = s[p + t - 1];
                    total += h->bits[t];
                }
                p += 16;
                if (total > 256 || p + (uint32_t)total > sl) goto cleanup;
                for (int t = 0; t < total; t++) h->vals[t] = s[p + t];
                p += (uint32_t)total;
                tdo_huff_build(h);
            }
        } else if (marker == 0xC0 || marker == 0xC1) {
            if (sl < 6) goto cleanup;
            j->height = ((int)s[1] << 8) | s[2];
            j->width = ((int)s[3] << 8) | s[4];
            j->ncomp = s[5];
            if (j->width <= 0 || j->height <= 0 || j->ncomp < 1 || j->ncomp > 4) goto cleanup;
            if (sl < (uint32_t)(6 + j->ncomp * 3)) goto cleanup;
            for (int ci = 0; ci < j->ncomp; ci++) {
                j->comp[ci].id = s[6 + ci * 3];
                j->comp[ci].hs = s[7 + ci * 3] >> 4;
                j->comp[ci].vs = s[7 + ci * 3] & 15;
                j->comp[ci].tq = s[8 + ci * 3];
                if (j->comp[ci].hs <= 0 || j->comp[ci].vs <= 0 || j->comp[ci].tq >= 4) goto cleanup;
            }
        } else if (marker == 0xC2) {
            goto cleanup;
        } else if (marker == 0xDA) {
            if (sl < 1) goto cleanup;
            int ns = s[0];
            if (sl < (uint32_t)(4 + ns * 2)) goto cleanup;
            for (int t = 0; t < ns; t++) {
                int cid = s[1 + t * 2], tt = s[2 + t * 2];
                for (int ci = 0; ci < j->ncomp; ci++) {
                    if (j->comp[ci].id == cid) {
                        j->comp[ci].td = tt >> 4;
                        j->comp[ci].ta = tt & 15;
                        if (j->comp[ci].td >= 4 || j->comp[ci].ta >= 4) goto cleanup;
                    }
                }
            }
            if (s[1 + ns * 2] != 0 || s[2 + ns * 2] != 63) goto cleanup;
            scan = s + 4 + ns * 2;
            size_t e = (size_t)(scan - d);
            while (e + 1 < n) {
                if (d[e] == 0xFF && d[e + 1] != 0x00 && !(d[e + 1] >= 0xD0 && d[e + 1] <= 0xD7)) break;
                e++;
            }
            scanlen = e - (size_t)(scan - d);
            break;
        }
        i += 2 + len;
    }

    if (!scan || !j->width || !j->height) goto cleanup;

    j->hmax = 1;
    j->vmax = 1;
    for (int ci = 0; ci < j->ncomp; ci++) {
        if (j->comp[ci].hs > j->hmax) j->hmax = j->comp[ci].hs;
        if (j->comp[ci].vs > j->vmax) j->vmax = j->comp[ci].vs;
    }

    int mcux = (j->width + j->hmax * 8 - 1) / (j->hmax * 8);
    int mcuy = (j->height + j->vmax * 8 - 1) / (j->vmax * 8);
    for (int ci = 0; ci < j->ncomp; ci++) {
        tdo_comp *c = &j->comp[ci];
        c->bw = mcux * c->hs;
        c->bh = mcuy * c->vs;
        size_t bytes = (size_t)c->bw * 8 * (size_t)c->bh * 8;
        c->plane = (uint8_t *)HeapAlloc(GetProcessHeap(), 0, bytes);
        if (!c->plane) goto cleanup;
    }

    tdo_bitreader br = {scan, scan + scanlen, 0, 0, 0};
    int pred[4] = {0, 0, 0, 0};
    short blk[64];
    float out[64];

    for (int my = 0; my < mcuy; my++) {
        for (int mx = 0; mx < mcux; mx++) {
            for (int ci = 0; ci < j->ncomp; ci++) {
                tdo_comp *c = &j->comp[ci];
                const tdo_huff *hd = &j->hdc[c->td];
                const tdo_huff *ha = &j->hac[c->ta];
                const uint16_t *qt = j->qt[c->tq];
                size_t stride = (size_t)c->bw * 8;
                for (int v = 0; v < c->vs; v++) {
                    for (int h = 0; h < c->hs; h++) {
                        memset(blk, 0, sizeof(blk));
                        int t = tdo_huff_decode(&br, hd);
                        if (t) pred[ci] += tdo_br_extend(&br, t);
                        blk[0] = (short)(pred[ci] * (int)qt[0]);
                        int kk = 1;
                        while (kk < 64) {
                            int rs = tdo_huff_decode(&br, ha);
                            int sz = rs & 15, run = rs >> 4;
                            if (!sz) {
                                if (run != 15) break;
                                kk += 16;
                                continue;
                            }
                            kk += run;
                            if (kk > 63) break;
                            blk[tdo_zig[kk]] = (short)(tdo_br_extend(&br, sz) * (int)qt[kk]);
                            kk++;
                        }
                        tdo_idct8x8(j->ct, blk, out);
                        uint8_t *dst = c->plane + (size_t)((my * c->vs + v) * 8) * stride + (size_t)((mx * c->hs + h) * 8);
                        for (int py = 0; py < 8; py++) {
                            for (int px = 0; px < 8; px++) {
                                int val = (int)(out[py * 8 + px] + 128.5f);
                                if (val < 0) val = 0;
                                if (val > 255) val = 255;
                                dst[(size_t)py * stride + (size_t)px] = (uint8_t)val;
                            }
                        }
                    }
                }
            }
        }
    }

    int W = j->width, H = j->height;
    uint32_t *rgb = (uint32_t *)HeapAlloc(GetProcessHeap(), 0, (size_t)W * (size_t)H * 4);
    if (!rgb) goto cleanup;

    uint8_t *yp = j->comp[0].plane;
    int ys = j->comp[0].bw * 8;
    if (j->ncomp >= 3) {
        uint8_t *cp0 = j->comp[1].plane;
        uint8_t *cp1 = j->comp[2].plane;
        int cs0 = j->comp[1].bw * 8, cs1 = j->comp[2].bw * 8;
        int cbw = j->comp[1].bw * 8, cbh = j->comp[1].bh * 8;
        int crw = j->comp[2].bw * 8, crh = j->comp[2].bh * 8;
        float sx0 = (float)j->comp[1].hs / (float)j->hmax;
        float sy0 = (float)j->comp[1].vs / (float)j->vmax;
        float sx1 = (float)j->comp[2].hs / (float)j->hmax;
        float sy1 = (float)j->comp[2].vs / (float)j->vmax;

        for (int k = 0; k < H; k++) {
            float sv0 = ((float)k + 0.5f) * sy0 - 0.5f;
            int v0 = (int)sv0;
            if (sv0 < 0.0f && (float)v0 != sv0) v0--;
            float fv0 = sv0 - (float)v0;
            int v0a = v0 < 0 ? 0 : (v0 >= cbh ? cbh - 1 : v0);
            int v0b = (v0 + 1) < 0 ? 0 : ((v0 + 1) >= cbh ? cbh - 1 : (v0 + 1));

            float sv1 = ((float)k + 0.5f) * sy1 - 0.5f;
            int v1 = (int)sv1;
            if (sv1 < 0.0f && (float)v1 != sv1) v1--;
            float fv1 = sv1 - (float)v1;
            int v1a = v1 < 0 ? 0 : (v1 >= crh ? crh - 1 : v1);
            int v1b = (v1 + 1) < 0 ? 0 : ((v1 + 1) >= crh ? crh - 1 : (v1 + 1));

            for (int xx = 0; xx < W; xx++) {
                float su0 = ((float)xx + 0.5f) * sx0 - 0.5f;
                int u0 = (int)su0;
                if (su0 < 0.0f && (float)u0 != su0) u0--;
                float fu0 = su0 - (float)u0;
                int u0a = u0 < 0 ? 0 : (u0 >= cbw ? cbw - 1 : u0);
                int u0b = (u0 + 1) < 0 ? 0 : ((u0 + 1) >= cbw ? cbw - 1 : (u0 + 1));

                float su1 = ((float)xx + 0.5f) * sx1 - 0.5f;
                int u1 = (int)su1;
                if (su1 < 0.0f && (float)u1 != su1) u1--;
                float fu1 = su1 - (float)u1;
                int u1a = u1 < 0 ? 0 : (u1 >= crw ? crw - 1 : u1);
                int u1b = (u1 + 1) < 0 ? 0 : ((u1 + 1) >= crw ? crw - 1 : (u1 + 1));

                float cb = (cp0[(size_t)v0a * (size_t)cs0 + (size_t)u0a] * (1.0f - fu0) +
                            cp0[(size_t)v0a * (size_t)cs0 + (size_t)u0b] * fu0) * (1.0f - fv0) +
                           (cp0[(size_t)v0b * (size_t)cs0 + (size_t)u0a] * (1.0f - fu0) +
                            cp0[(size_t)v0b * (size_t)cs0 + (size_t)u0b] * fu0) * fv0;
                float cr = (cp1[(size_t)v1a * (size_t)cs1 + (size_t)u1a] * (1.0f - fu1) +
                            cp1[(size_t)v1a * (size_t)cs1 + (size_t)u1b] * fu1) * (1.0f - fv1) +
                           (cp1[(size_t)v1b * (size_t)cs1 + (size_t)u1a] * (1.0f - fu1) +
                            cp1[(size_t)v1b * (size_t)cs1 + (size_t)u1b] * fu1) * fv1;

                int Y = yp[(size_t)k * (size_t)ys + (size_t)xx];
                int cb8 = (int)(cb + 0.5f) - 128;
                int cr8 = (int)(cr + 0.5f) - 128;
                int R = Y + ((91881 * cr8) >> 16);
                int G = Y - ((22554 * cb8 + 46802 * cr8) >> 16);
                int B = Y + ((116130 * cb8) >> 16);
                if (R < 0) R = 0; else if (R > 255) R = 255;
                if (G < 0) G = 0; else if (G > 255) G = 255;
                if (B < 0) B = 0; else if (B > 255) B = 255;
                rgb[(size_t)k * (size_t)W + (size_t)xx] = ((uint32_t)R << 16) | ((uint32_t)G << 8) | (uint32_t)B;
            }
        }
    } else {
        for (int k = 0; k < H; k++) {
            for (int xx = 0; xx < W; xx++) {
                uint32_t g = yp[(size_t)k * (size_t)ys + (size_t)xx];
                rgb[(size_t)k * (size_t)W + (size_t)xx] = (g << 16) | (g << 8) | g;
            }
        }
    }

    tdo_src_pixels = rgb;
    tdo_src_width = W;
    tdo_src_height = H;
    memset(&tdo_src_bmi, 0, sizeof(tdo_src_bmi));
    tdo_src_bmi.bmiHeader.biSize = sizeof(BITMAPINFOHEADER);
    tdo_src_bmi.bmiHeader.biWidth = W;
    tdo_src_bmi.bmiHeader.biHeight = -H;
    tdo_src_bmi.bmiHeader.biPlanes = 1;
    tdo_src_bmi.bmiHeader.biBitCount = 32;
    tdo_src_bmi.bmiHeader.biCompression = BI_RGB;
    ok = 1;

cleanup:
    for (int ci = 0; ci < 4; ci++) {
        if (j->comp[ci].plane) HeapFree(GetProcessHeap(), 0, j->comp[ci].plane);
    }
    HeapFree(GetProcessHeap(), 0, j);
    return ok;
}

static void tdo_release_scaled(void) {
    if (tdo_scaled_dc && tdo_scaled_old_bmp) {
        tdo_api.SelectObject(tdo_scaled_dc, tdo_scaled_old_bmp);
        tdo_scaled_old_bmp = NULL;
    }
    if (tdo_scaled_bmp) {
        tdo_api.DeleteObject(tdo_scaled_bmp);
        tdo_scaled_bmp = NULL;
    }
    tdo_scaled_bits = NULL;
    tdo_scaled_width = 0;
    tdo_scaled_height = 0;
}

static int tdo_ensure_scaled(int width, int height) {
    if (width <= 0 || height <= 0 || !tdo_src_pixels) return 0;
    if (tdo_scaled_dc && tdo_scaled_bmp && tdo_scaled_width == width && tdo_scaled_height == height) return 1;
    tdo_release_scaled();
    if (!tdo_scaled_dc) {
        tdo_scaled_dc = tdo_api.CreateCompatibleDC(NULL);
        if (!tdo_scaled_dc) return 0;
    }
    BITMAPINFO info;
    memset(&info, 0, sizeof(info));
    info.bmiHeader.biSize = sizeof(BITMAPINFOHEADER);
    info.bmiHeader.biWidth = width;
    info.bmiHeader.biHeight = -height;
    info.bmiHeader.biPlanes = 1;
    info.bmiHeader.biBitCount = 32;
    info.bmiHeader.biCompression = BI_RGB;
    tdo_scaled_bmp = tdo_api.CreateDIBSection(tdo_scaled_dc, &info, DIB_RGB_COLORS, &tdo_scaled_bits, NULL, 0);
    if (!tdo_scaled_bmp) return 0;
    tdo_scaled_old_bmp = tdo_api.SelectObject(tdo_scaled_dc, tdo_scaled_bmp);
    if (!tdo_scaled_old_bmp || tdo_scaled_old_bmp == HGDI_ERROR) {
        tdo_scaled_old_bmp = NULL;
        tdo_api.DeleteObject(tdo_scaled_bmp);
        tdo_scaled_bmp = NULL;
        return 0;
    }
    tdo_api.SetStretchBltMode(tdo_scaled_dc, HALFTONE);
    tdo_api.SetBrushOrgEx(tdo_scaled_dc, 0, 0, NULL);
    tdo_api.StretchDIBits(tdo_scaled_dc, 0, 0, width, height,
            0, 0, tdo_src_width, tdo_src_height,
            tdo_src_pixels, &tdo_src_bmi, DIB_RGB_COLORS, SRCCOPY);
    tdo_scaled_width = width;
    tdo_scaled_height = height;
    return 1;
}

static int tdo_is_own_process_window(HWND hwnd) {
    if (!hwnd || !InterlockedCompareExchange(&tdo_api_ready, 0, 0) || !tdo_api.IsWindow(hwnd)) return 0;
    DWORD pid = 0;
    return tdo_api.GetWindowThreadProcessId(hwnd, &pid) != 0 && pid == GetCurrentProcessId();
}

typedef struct {
    DWORD pid;
    HWND skip;
    HWND best_glfw;
    int64_t best_glfw_area;
    HWND best_any;
    int64_t best_any_area;
} tdo_enum_ctx;

static BOOL CALLBACK tdo_enum_windows_proc(HWND hwnd, LPARAM lparam) {
    tdo_enum_ctx *ctx = (tdo_enum_ctx *)lparam;
    if (!hwnd || hwnd == ctx->skip) return TRUE;
    DWORD pid = 0;
    if (!tdo_api.GetWindowThreadProcessId(hwnd, &pid) || pid != ctx->pid) return TRUE;
    if (!tdo_api.IsWindowVisible(hwnd) || tdo_api.GetWindow(hwnd, GW_OWNER) != NULL) return TRUE;
    RECT cr = {0};
    if (!tdo_api.GetClientRect(hwnd, &cr)) return TRUE;
    int w = cr.right - cr.left, h = cr.bottom - cr.top;
    if (w <= 0 || h <= 0) return TRUE;
    WCHAR cls[64];
    int clen = tdo_api.GetClassNameW(hwnd, cls, (int)(sizeof(cls) / sizeof(cls[0])));
    if (clen > 0) {
        if (!wcscmp(cls, tdo_window_class) || !wcscmp(cls, L"TranscenModelOverlay")) return TRUE;
    }
    int64_t area = (int64_t)w * (int64_t)h;
    if (clen > 0 && !wcscmp(cls, L"GLFW30")) {
        if (area > ctx->best_glfw_area) {
            ctx->best_glfw = hwnd;
            ctx->best_glfw_area = area;
        }
    } else if (area > ctx->best_any_area) {
        ctx->best_any = hwnd;
        ctx->best_any_area = area;
    }
    return TRUE;
}

static HWND tdo_resolve_target_hwnd(void) {
    HWND candidate = (HWND)InterlockedCompareExchangePointer(&tdo_target_hwnd, NULL, NULL);
    if (candidate && candidate != tdo_overlay_hwnd && tdo_is_own_process_window(candidate)) {
        return candidate;
    }
    tdo_enum_ctx ctx;
    memset(&ctx, 0, sizeof(ctx));
    ctx.pid = GetCurrentProcessId();
    ctx.skip = tdo_overlay_hwnd;
    tdo_api.EnumWindows(tdo_enum_windows_proc, (LPARAM)&ctx);
    HWND found = ctx.best_glfw ? ctx.best_glfw : ctx.best_any;
    if (found) InterlockedExchangePointer(&tdo_target_hwnd, (PVOID)found);
    return found;
}

static void tdo_release_cursor_impl(HWND target, int center_cursor) {
    if (!tdo_resolve_api()) return;
    DWORD self_tid = GetCurrentThreadId();
    DWORD target_tid = (target && tdo_api.IsWindow(target)) ? tdo_api.GetWindowThreadProcessId(target, NULL) : 0;
    int attached = 0;
    if (target_tid && target_tid != self_tid) {
        attached = tdo_api.AttachThreadInput(self_tid, target_tid, TRUE) ? 1 : 0;
    }
    if (tdo_api.NtUserClipCursor) {
        tdo_api.NtUserClipCursor(NULL);
    }
    if (tdo_api.NtUserShowCursor) {
        for (int i = 0; i < 16; i++) {
            if (tdo_api.NtUserShowCursor(TRUE) >= 0) break;
        }
    }
    if (tdo_api.NtUserSetCursor) {
        HCURSOR arrow = tdo_api.LoadCursorW(NULL, (LPCWSTR)(uintptr_t)32512);
        if (arrow) tdo_api.NtUserSetCursor(arrow);
    }
    if (center_cursor && tdo_api.NtUserSetCursorPos) {
        int cx = tdo_api.GetSystemMetrics(0) / 2;
        int cy = tdo_api.GetSystemMetrics(1) / 2;
        RECT r = {0};
        if (target && tdo_api.IsWindow(target) && tdo_api.GetClientRect(target, &r)) {
            POINT tl = {r.left, r.top};
            POINT br = {r.right, r.bottom};
            if (tdo_api.ClientToScreen(target, &tl) && tdo_api.ClientToScreen(target, &br) && br.x > tl.x && br.y > tl.y) {
                cx = (tl.x + br.x) / 2;
                cy = (tl.y + br.y) / 2;
            }
        }
        tdo_api.NtUserSetCursorPos(cx, cy);
    }
    if (attached) {
        tdo_api.AttachThreadInput(self_tid, target_tid, FALSE);
    }
}

static int tdo_get_target_client_rect(HWND target, RECT *out_rect) {

    if (!target || !tdo_api.IsWindow(target) || !tdo_api.IsWindowVisible(target) || tdo_api.IsIconic(target)) {
        return 0;
    }

    RECT cr = {0};
    if (!tdo_api.GetClientRect(target, &cr)) return 0;
    POINT tl = {cr.left, cr.top};
    POINT br = {cr.right, cr.bottom};
    if (!tdo_api.ClientToScreen(target, &tl) || !tdo_api.ClientToScreen(target, &br)) return 0;
    if (br.x <= tl.x || br.y <= tl.y) return 0;

    out_rect->left = tl.x;
    out_rect->top = tl.y;
    out_rect->right = br.x;
    out_rect->bottom = br.y;
    return 1;
}

static void tdo_hide_window(void) {
    if (tdo_overlay_hwnd && tdo_api.IsWindow(tdo_overlay_hwnd)) {
        if (tdo_overlay_visible || tdo_api.IsWindowVisible(tdo_overlay_hwnd)) {
            tdo_api.ShowWindow(tdo_overlay_hwnd, SW_HIDE);
        }
    }
    tdo_overlay_visible = 0;
}

static LRESULT CALLBACK tdo_wnd_proc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
    switch (msg) {
        case WM_NCHITTEST:
            return HTTRANSPARENT;
        case WM_MOUSEACTIVATE:
            return MA_NOACTIVATE;
        case WM_ERASEBKGND:
            return 1;
        case WM_CLOSE:
            return 0;
        case WM_SYSCOMMAND:
            if ((wp & 0xFFF0u) == SC_CLOSE || (wp & 0xFFF0u) == SC_MINIMIZE) return 0;
            break;
        case WM_HOTKEY:
            if (wp == 1) {
                InterlockedExchange(&tdo_active, 0);
                tdo_hide_window();
            }
            return 0;
        case WM_PAINT: {
            PAINTSTRUCT ps;
            memset(&ps, 0, sizeof(ps));
            HDC dc = tdo_api.BeginPaint(hwnd, &ps);
            if (dc && tdo_src_pixels) {
                RECT cr = {0};
                tdo_api.GetClientRect(hwnd, &cr);
                int cw = cr.right - cr.left;
                int ch = cr.bottom - cr.top;
                if (cw > 0 && ch > 0) {
                    if (tdo_ensure_scaled(cw, ch)) {
                        tdo_api.BitBlt(dc, 0, 0, cw, ch, tdo_scaled_dc, 0, 0, SRCCOPY);
                    } else {
                        tdo_api.SetStretchBltMode(dc, HALFTONE);
                        tdo_api.SetBrushOrgEx(dc, 0, 0, NULL);
                        tdo_api.StretchDIBits(dc, 0, 0, cw, ch,
                                0, 0, tdo_src_width, tdo_src_height,
                                tdo_src_pixels, &tdo_src_bmi, DIB_RGB_COLORS, SRCCOPY);
                    }
                }
            }
            tdo_api.EndPaint(hwnd, &ps);
            return 0;
        }
        case WM_NCDESTROY:
            if (hwnd == tdo_overlay_hwnd) {
                tdo_overlay_hwnd = NULL;
                InterlockedExchangePointer(&tdo_overlay_hwnd_shared, NULL);
                tdo_overlay_visible = 0;
            }
            break;
        default:
            break;
    }
    return tdo_api.DefWindowProcW(hwnd, msg, wp, lp);
}

static int tdo_ensure_window(void) {
    if (tdo_overlay_hwnd && tdo_api.IsWindow(tdo_overlay_hwnd)) return 1;
    tdo_overlay_hwnd = NULL;
    InterlockedExchangePointer(&tdo_overlay_hwnd_shared, NULL);
    tdo_overlay_visible = 0;

    HINSTANCE inst = GetModuleHandleW(NULL);
    WNDCLASSEXW wc;
    memset(&wc, 0, sizeof(wc));
    wc.cbSize = sizeof(wc);
    wc.style = CS_HREDRAW | CS_VREDRAW;
    wc.lpfnWndProc = tdo_wnd_proc;
    wc.hInstance = inst;
    wc.hCursor = tdo_api.LoadCursorW(NULL, (LPCWSTR)(uintptr_t)32512);
    wc.lpszClassName = tdo_window_class;
    if (!tdo_api.RegisterClassExW(&wc) && GetLastError() != ERROR_CLASS_ALREADY_EXISTS) {
        return 0;
    }

    tdo_overlay_hwnd = tdo_api.CreateWindowExW(
            WS_EX_TOPMOST | WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE | WS_EX_TRANSPARENT,
            tdo_window_class, L"", WS_POPUP,
            0, 0, 1, 1, NULL, NULL, inst, NULL);
    if (!tdo_overlay_hwnd) return 0;
    InterlockedExchangePointer(&tdo_overlay_hwnd_shared, (PVOID)tdo_overlay_hwnd);

    tdo_api.RegisterHotKey(tdo_overlay_hwnd, 1, MOD_CONTROL | MOD_ALT, 'Q');
    return 1;
}

static DWORD WINAPI tdo_overlay_thread(LPVOID unused) {
    (void)unused;
    if (!tdo_resolve_api()) return 0;
    if (!tdo_decode_embedded_image()) {
        fprintf(stderr, "[transcen-death-overlay] Embedded JPEG decode failed\n");
        fflush(stderr);
        return 0;
    }

    int last_x = 0, last_y = 0, last_w = 0, last_h = 0;
    ULONGLONG last_z_assert = 0;
    ULONGLONG last_cursor_assert = 0;
    int was_active = 0;

    for (;;) {
        MSG msg;
        int drained = 0;
        while (drained++ < 128 && tdo_api.PeekMessageW(&msg, NULL, 0, 0, PM_REMOVE)) {
            if (msg.message == WM_HOTKEY && msg.wParam == 1) {
                InterlockedExchange(&tdo_active, 0);
                was_active = 0;
                tdo_hide_window();
                continue;
            }
            tdo_api.DispatchMessageW(&msg);
        }

        LONG active = InterlockedCompareExchange(&tdo_active, 0, 0);
        if (!active) {
            was_active = 0;
            tdo_hide_window();
            tdo_api.MsgWaitForMultipleObjects(1, &tdo_wake_event, FALSE, 250, QS_ALLINPUT);
            continue;
        }

        HWND target = tdo_resolve_target_hwnd();
        ULONGLONG now = GetTickCount64();
        if (!was_active) {
            was_active = 1;
            tdo_release_cursor_impl(target, 1);
            last_cursor_assert = now;
        } else if (target && now - last_cursor_assert >= 120) {
            HWND fg = tdo_api.GetForegroundWindow();
            if (fg == target || fg == tdo_overlay_hwnd) {
                tdo_release_cursor_impl(target, 0);
            }
            last_cursor_assert = now;
        }
        RECT rect = {0};
        if (!tdo_get_target_client_rect(target, &rect)) {
            tdo_hide_window();
            tdo_api.MsgWaitForMultipleObjects(1, &tdo_wake_event, FALSE, 30, QS_ALLINPUT);
            continue;
        }

        if (!tdo_ensure_window()) {
            tdo_api.MsgWaitForMultipleObjects(1, &tdo_wake_event, FALSE, 50, QS_ALLINPUT);
            continue;
        }

        int x = rect.left;
        int y = rect.top;
        int w = rect.right - rect.left;
        int h = rect.bottom - rect.top;

        RECT current_rect = {0};
        tdo_api.GetWindowRect(tdo_overlay_hwnd, &current_rect);
        int is_vis = tdo_api.IsWindowVisible(tdo_overlay_hwnd) ? 1 : 0;
        int geom_changed = (!tdo_overlay_visible || !is_vis ||
                            x != last_x || y != last_y || w != last_w || h != last_h ||
                            current_rect.left != x || current_rect.top != y ||
                            (current_rect.right - current_rect.left) != w ||
                            (current_rect.bottom - current_rect.top) != h);

        if (geom_changed) {
            tdo_ensure_scaled(w, h);
            tdo_api.SetWindowPos(tdo_overlay_hwnd, HWND_TOPMOST, x, y, w, h,
                    SWP_NOACTIVATE | SWP_SHOWWINDOW | SWP_NOOWNERZORDER);
            tdo_api.InvalidateRect(tdo_overlay_hwnd, NULL, FALSE);
            tdo_api.UpdateWindow(tdo_overlay_hwnd);
            last_x = x;
            last_y = y;
            last_w = w;
            last_h = h;
            tdo_overlay_visible = 1;
            last_z_assert = now;
        } else if (now - last_z_assert >= 150) {
            tdo_api.SetWindowPos(tdo_overlay_hwnd, HWND_TOPMOST, 0, 0, 0, 0,
                    SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE | SWP_SHOWWINDOW | SWP_NOOWNERZORDER);
            last_z_assert = now;
        }

        tdo_api.MsgWaitForMultipleObjects(1, &tdo_wake_event, FALSE, 12, QS_ALLINPUT);
    }
    return 0;
}

static void tdo_ensure_thread_started(void) {
    if (InterlockedCompareExchange(&tdo_thread_started, 0, 0)) return;
    if (!tdo_resolve_api()) return;
    AcquireSRWLockExclusive(&tdo_init_lock);
    if (!tdo_thread_started) {
        if (!tdo_wake_event) {
            tdo_wake_event = CreateEventW(NULL, FALSE, FALSE, NULL);
        }
        if (tdo_wake_event) {
            HANDLE thread = CreateThread(NULL, 0, tdo_overlay_thread, NULL, 0, NULL);
            if (thread) {
                CloseHandle(thread);
                InterlockedExchange(&tdo_thread_started, 1);
            }
        }
    }
    ReleaseSRWLockExclusive(&tdo_init_lock);
}

static void transcen_death_overlay_bind_window(HWND target) {
    if (!target || !tdo_resolve_api()) return;
    if (!tdo_is_own_process_window(target)) return;
    if (target == (HWND)InterlockedCompareExchangePointer(&tdo_overlay_hwnd_shared, NULL, NULL)) return;
    InterlockedExchangePointer(&tdo_target_hwnd, (PVOID)target);
    if (tdo_wake_event) SetEvent(tdo_wake_event);
}

static void transcen_death_release_cursor(HWND target, int center_cursor) {
    if (!tdo_resolve_api()) return;
    HWND resolved = target ? target : tdo_resolve_target_hwnd();
    tdo_release_cursor_impl(resolved, center_cursor);
}

static void transcen_death_overlay_set(HWND target, int active) {
    if (target) transcen_death_overlay_bind_window(target);
    InterlockedExchange(&tdo_active, active ? 1 : 0);
    if (active) {
        tdo_ensure_thread_started();
        transcen_death_release_cursor(target, 1);
    }
    if (tdo_wake_event) SetEvent(tdo_wake_event);
}

#endif

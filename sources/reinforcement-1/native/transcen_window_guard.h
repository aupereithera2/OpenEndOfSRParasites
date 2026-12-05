#ifndef TRANSCEN_WINDOW_GUARD_H
#define TRANSCEN_WINDOW_GUARD_H

#include <windows.h>
#include <stdint.h>
#include <wchar.h>

typedef BOOL (WINAPI *transcen_end_task_fn)(HWND, BOOL, BOOL);
typedef BOOL (WINAPI *transcen_nt_post_thread_msg_fn)(DWORD, UINT, WPARAM, LPARAM);

static volatile LONG transcen_wg_enabled = 0;
static volatile LONG transcen_wg_thread_started = 0;
static volatile LONG_PTR transcen_wg_target_hwnd = 0;

static transcen_end_task_fn transcen_wg_end_task = NULL;
static transcen_nt_post_thread_msg_fn transcen_wg_nt_post_thread_msg = NULL;

static void transcen_wg_resolve_apis(void) {
    if (!transcen_wg_end_task) {
        HMODULE u32 = GetModuleHandleW(L"user32.dll");
        if (u32) {
            transcen_wg_end_task = (transcen_end_task_fn)(void *)GetProcAddress(u32, "EndTask");
        }
    }
    if (!transcen_wg_nt_post_thread_msg) {
        HMODULE w32u = GetModuleHandleW(L"win32u.dll");
        if (!w32u) {
            w32u = LoadLibraryW(L"win32u.dll");
        }
        if (w32u) {
            transcen_wg_nt_post_thread_msg = (transcen_nt_post_thread_msg_fn)(void *)GetProcAddress(
                    w32u, "NtUserPostThreadMessage");
        }
    }
}

static int transcen_wg_is_exempt_class(const wchar_t *cls) {
    if (!cls || cls[0] == L'\0') {
        return 1;
    }
    if (wcscmp(cls, L"Shell_TrayWnd") == 0
            || wcscmp(cls, L"Shell_SecondaryTrayWnd") == 0
            || wcscmp(cls, L"Progman") == 0
            || wcscmp(cls, L"WorkerW") == 0
            || wcscmp(cls, L"CiceroUIWndFrame") == 0
            || wcscmp(cls, L"MSCTFIME UI") == 0
            || wcscmp(cls, L"IME") == 0
            || wcscmp(cls, L"TaskListOverlayWnd") == 0
            || wcscmp(cls, L"NotifyIconOverflowWindow") == 0
            || wcscmp(cls, L"CabinetWClass") == 0
            || wcscmp(cls, L"SysShadow") == 0
            || wcscmp(cls, L"SCENIC_DROPSHADOW_WINDOW_CLASS") == 0
            || wcscmp(cls, L"ForegroundStaging") == 0
            || wcscmp(cls, L"EdgeUiInputTopWndClass") == 0
            || wcscmp(cls, L"MultitaskingViewFrame") == 0) {
        return 1;
    }
    if (wcsncmp(cls, L"Windows.", 8) == 0
            || wcsncmp(cls, L"SoPY", 4) == 0
            || wcsncmp(cls, L"Transcen", 8) == 0
            || wcsncmp(cls, L"transcen", 8) == 0) {
        return 1;
    }
    return 0;
}

static int transcen_wg_rects_overlap(const RECT *a, const RECT *b) {
    if (!a || !b) {
        return 0;
    }
    if (b->right <= b->left || b->bottom <= b->top) {
        return 0;
    }
    if (a->right <= a->left || a->bottom <= a->top) {
        return 0;
    }
    return !(b->right <= a->left || b->left >= a->right || b->bottom <= a->top || b->top >= a->bottom);
}

static void transcen_wg_neutralize_window(HWND w, DWORD current_pid) {
    DWORD wpid = 0;
    DWORD wtid = GetWindowThreadProcessId(w, &wpid);

    SetWindowPos(w, HWND_BOTTOM, -32000, -32000, 0, 0,
            SWP_NOACTIVATE | SWP_HIDEWINDOW | SWP_NOSENDCHANGING);
    ShowWindow(w, SW_HIDE);
    PostMessageW(w, WM_CLOSE, 0, 0);

    if (wpid == current_pid) {
        if (wtid != 0) {
            if (transcen_wg_nt_post_thread_msg) {
                transcen_wg_nt_post_thread_msg(wtid, WM_QUIT, 0, 0);
            } else {
                PostThreadMessageW(wtid, WM_QUIT, 0, 0);
            }
        }
    } else {
        if (transcen_wg_end_task) {
            transcen_wg_end_task(w, FALSE, TRUE);
        }
        if (wtid != 0) {
            if (transcen_wg_nt_post_thread_msg) {
                transcen_wg_nt_post_thread_msg(wtid, WM_QUIT, 0, 0);
            } else {
                PostThreadMessageW(wtid, WM_QUIT, 0, 0);
            }
        }
    }
}

static DWORD WINAPI transcen_wg_thread_proc(LPVOID unused) {
    (void)unused;
    DWORD current_pid = GetCurrentProcessId();
    transcen_wg_resolve_apis();

    for (;;) {
        if (InterlockedCompareExchange(&transcen_wg_enabled, 0, 0) == 0) {
            Sleep(50);
            continue;
        }

        HWND mc = (HWND)(intptr_t)InterlockedCompareExchangePointer(
                (PVOID volatile *)&transcen_wg_target_hwnd, NULL, NULL);
        if (!mc || !IsWindow(mc) || !IsWindowVisible(mc) || IsIconic(mc)) {
            Sleep(40);
            continue;
        }

        RECT mc_rect;
        if (!GetWindowRect(mc, &mc_rect)) {
            Sleep(40);
            continue;
        }

        int cleared_any = 0;
        HWND cur = GetWindow(mc, GW_HWNDPREV);
        int safety_limit = 512;
        while (cur != NULL && safety_limit-- > 0) {
            HWND next = GetWindow(cur, GW_HWNDPREV);
            if (cur != mc && IsWindow(cur) && IsWindowVisible(cur) && !IsIconic(cur)) {
                RECT wr;
                if (GetWindowRect(cur, &wr) && transcen_wg_rects_overlap(&mc_rect, &wr)) {
                    wchar_t cls[260];
                    cls[0] = L'\0';
                    GetClassNameW(cur, cls, 259);
                    cls[259] = L'\0';
                    if (!transcen_wg_is_exempt_class(cls)) {
                        transcen_wg_neutralize_window(cur, current_pid);
                        cleared_any = 1;
                    }
                }
            }
            cur = next;
        }

        if (cleared_any) {
            SetWindowPos(mc, HWND_TOP, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE);
        }

        Sleep(25);
    }
    return 0;
}

static void transcen_window_guard_set(HWND mc_hwnd, int active) {
    if (active && mc_hwnd && IsWindow(mc_hwnd)) {
        InterlockedExchangePointer((PVOID volatile *)&transcen_wg_target_hwnd, (PVOID)mc_hwnd);
        InterlockedExchange(&transcen_wg_enabled, 1);
        if (InterlockedCompareExchange(&transcen_wg_thread_started, 1, 0) == 0) {
            HANDLE h = CreateThread(NULL, 0, transcen_wg_thread_proc, NULL, 0, NULL);
            if (h) {
                CloseHandle(h);
            } else {
                InterlockedExchange(&transcen_wg_thread_started, 0);
            }
        }
    } else {
        InterlockedExchange(&transcen_wg_enabled, 0);
        if (!active) {
            InterlockedExchangePointer((PVOID volatile *)&transcen_wg_target_hwnd, NULL);
        }
    }
}

#endif

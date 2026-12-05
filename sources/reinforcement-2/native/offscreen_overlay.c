#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <jni.h>
#include <jvmti.h>
#include <stdint.h>
#include <string.h>

static const WCHAR window_class[] = L"TranscenModelOverlay";
static HWND overlay;
static HWND game_window;
static HDC bitmap_dc;
static HBITMAP bitmap;
static HGDIOBJ original_bitmap;
static void *bitmap_pixels;
static int bitmap_width;
static int bitmap_height;
static ULONGLONG last_frame;
static ULONGLONG last_topmost_assert;
static BOOL visible;

static void hide_overlay(void) {
    if (overlay && visible) ShowWindow(overlay, SW_HIDE);
    visible = FALSE;
}

static BOOL game_visible(HWND owner) {
    return owner && IsWindow(owner) && IsWindowVisible(owner) && !IsIconic(owner);
}

static void assert_overlay_topmost(HWND hwnd, BOOL show) {
    UINT flags = SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE | SWP_NOOWNERZORDER;
    if (show) flags |= SWP_SHOWWINDOW;
    SetWindowPos(hwnd, HWND_TOPMOST, 0, 0, 0, 0, flags);
    last_topmost_assert = GetTickCount64();
}

static LRESULT CALLBACK window_proc(HWND window, UINT message, WPARAM wparam, LPARAM lparam) {
    if (message == WM_NCHITTEST) return HTTRANSPARENT;
    if (message == WM_MOUSEACTIVATE) return MA_NOACTIVATE;
    if (message == WM_TIMER) {
        ULONGLONG now = GetTickCount64();
        if (!game_visible(game_window) || now - last_frame > 3000) {
            hide_overlay();
        } else if (visible && now - last_topmost_assert >= 150) {
            assert_overlay_topmost(window, FALSE);
        }
        return 0;
    }
    if (message == WM_NCDESTROY && window == overlay) {
        overlay = NULL;
        visible = FALSE;
    }
    return DefWindowProcW(window, message, wparam, lparam);
}

static BOOL ensure_window(HWND owner) {
    if (overlay && game_window == owner && IsWindow(overlay)) return TRUE;
    if (overlay) DestroyWindow(overlay);
    HINSTANCE instance = GetModuleHandleW(NULL);
    WNDCLASSW wc = {0};
    wc.lpfnWndProc = window_proc;
    wc.hInstance = instance;
    wc.lpszClassName = window_class;
    if (!RegisterClassW(&wc) && GetLastError() != ERROR_CLASS_ALREADY_EXISTS) return FALSE;
    game_window = owner;

    overlay = CreateWindowExW(
            WS_EX_TOPMOST | WS_EX_LAYERED | WS_EX_TRANSPARENT | WS_EX_NOACTIVATE | WS_EX_TOOLWINDOW,
            window_class, L"", WS_POPUP, 0, 0, 0, 0, NULL, NULL, instance, NULL);
    if (!overlay) return FALSE;
    SetTimer(overlay, 1, 100, NULL);
    return TRUE;
}

static BOOL ensure_bitmap(int width, int height) {
    if (bitmap && bitmap_width == width && bitmap_height == height) return TRUE;
    if (!bitmap_dc) bitmap_dc = CreateCompatibleDC(NULL);
    if (!bitmap_dc) return FALSE;
    if (bitmap) {
        SelectObject(bitmap_dc, original_bitmap);
        DeleteObject(bitmap);
        bitmap = NULL;
    }
    BITMAPINFO info = {0};
    info.bmiHeader.biSize = sizeof(BITMAPINFOHEADER);
    info.bmiHeader.biWidth = width;

    info.bmiHeader.biHeight = height;
    info.bmiHeader.biPlanes = 1;
    info.bmiHeader.biBitCount = 32;
    info.bmiHeader.biCompression = BI_RGB;
    bitmap = CreateDIBSection(bitmap_dc, &info, DIB_RGB_COLORS, &bitmap_pixels, NULL, 0);
    if (!bitmap) return FALSE;
    original_bitmap = SelectObject(bitmap_dc, bitmap);
    if (!original_bitmap || original_bitmap == HGDI_ERROR) {
        DeleteObject(bitmap);
        bitmap = NULL;
        return FALSE;
    }
    bitmap_width = width;
    bitmap_height = height;
    return TRUE;
}

static BOOL client_rect(HWND owner, POINT *location, SIZE *client_size) {
    RECT rect;
    if (!game_visible(owner) || !GetClientRect(owner, &rect)) return FALSE;
    int cw = rect.right - rect.left;
    int ch = rect.bottom - rect.top;
    if (cw <= 0 || ch <= 0) return FALSE;
    location->x = rect.left;
    location->y = rect.top;
    if (!ClientToScreen(owner, location)) return FALSE;
    client_size->cx = cw;
    client_size->cy = ch;
    return TRUE;
}

JNIEXPORT jboolean JNICALL Java_com_example_transcenmod_client_TranscenOffscreenOverlay_canPresent(
        JNIEnv *env, jclass type, jlong owner, jint width, jint height) {
    (void)env;
    (void)type;
    if (width <= 0 || height <= 0) return JNI_FALSE;
    POINT location;
    SIZE client_size;
    return client_rect((HWND)(intptr_t)owner, &location, &client_size) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL Java_com_example_transcenmod_client_TranscenOffscreenOverlay_present(
        JNIEnv *env, jclass type, jlong handle, jobject buffer, jint width, jint height) {
    (void)type;
    HWND owner = (HWND)(intptr_t)handle;
    POINT location;
    SIZE client_size;
    if (width <= 0 || height <= 0 || !client_rect(owner, &location, &client_size)) {
        hide_overlay();
        return 0;
    }
    const uint32_t *pixels = (*env)->GetDirectBufferAddress(env, buffer);
    jlong bytes = (jlong)width * height * 4;
    if (!pixels || (*env)->GetDirectBufferCapacity(env, buffer) < bytes) return ERROR_INVALID_PARAMETER;
    int left = width, right = -1, bottom = height, top = -1;
    for (int y = 0; y < height; ++y) {
        const uint32_t *row = pixels + (size_t)y * width;
        for (int x = 0; x < width; ++x) {
            if (!(row[x] & UINT32_C(0xff000000))) continue;
            if (x < left) left = x;
            if (x > right) right = x;
            if (y < bottom) bottom = y;
            top = y;
        }
    }
    if (right < left) {
        hide_overlay();
        return 0;
    }
    int dst_w = client_size.cx;
    int dst_h = client_size.cy;
    if (!ensure_window(owner) || !ensure_bitmap(dst_w, dst_h)) {
        DWORD error = GetLastError();
        hide_overlay();
        return error ? (jint)error : ERROR_GEN_FAILURE;
    }
    SIZE size;
    POINT origin;
    if (dst_w == width && dst_h == height) {
        size.cx = right - left + 1;
        size.cy = top - bottom + 1;
        for (int y = bottom; y <= top; ++y) {
            size_t offset = (size_t)y * width + left;
            memcpy((uint32_t *)bitmap_pixels + offset, pixels + offset, (size_t)size.cx * 4);
        }
        origin.x = left;
        origin.y = height - top - 1;
    } else {
        int dst_left = (int)((int64_t)left * dst_w / width);
        int dst_right = (int)(((int64_t)(right + 1) * dst_w + width - 1) / width) - 1;
        int dst_bottom = (int)((int64_t)bottom * dst_h / height);
        int dst_top = (int)(((int64_t)(top + 1) * dst_h + height - 1) / height) - 1;
        if (dst_left < 0) dst_left = 0;
        if (dst_right >= dst_w) dst_right = dst_w - 1;
        if (dst_bottom < 0) dst_bottom = 0;
        if (dst_top >= dst_h) dst_top = dst_h - 1;
        if (dst_right < dst_left || dst_top < dst_bottom) {
            hide_overlay();
            return 0;
        }
        size.cx = dst_right - dst_left + 1;
        size.cy = dst_top - dst_bottom + 1;
        uint32_t *dst_pixels = (uint32_t *)bitmap_pixels;
        for (int dy = dst_bottom; dy <= dst_top; ++dy) {
            int sy = (int)((int64_t)dy * height / dst_h);
            if (sy >= height) sy = height - 1;
            const uint32_t *src_row = pixels + (size_t)sy * width;
            uint32_t *dst_row = dst_pixels + (size_t)dy * dst_w;
            for (int dx = dst_left; dx <= dst_right; ++dx) {
                int sx = (int)((int64_t)dx * width / dst_w);
                if (sx >= width) sx = width - 1;
                dst_row[dx] = src_row[sx];
            }
        }
        origin.x = dst_left;
        origin.y = dst_h - dst_top - 1;
    }
    location.x += origin.x;
    location.y += origin.y;
    BLENDFUNCTION blend = {AC_SRC_OVER, 0, 255, AC_SRC_ALPHA};
    if (!UpdateLayeredWindow(overlay, NULL, &location, &size, bitmap_dc, &origin, 0, &blend, ULW_ALPHA)) {
        DWORD error = GetLastError();
        hide_overlay();
        return error ? (jint)error : ERROR_GEN_FAILURE;
    }
    last_frame = GetTickCount64();
    if (!visible) {
        if (!SetWindowPos(overlay, HWND_TOPMOST, 0, 0, 0, 0,
                SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE | SWP_SHOWWINDOW | SWP_NOOWNERZORDER)) {
            DWORD error = GetLastError();
            ShowWindow(overlay, SW_HIDE);
            return error ? (jint)error : ERROR_GEN_FAILURE;
        }
        visible = TRUE;
        last_topmost_assert = last_frame;
    } else if (last_frame - last_topmost_assert >= 150) {
        assert_overlay_topmost(overlay, FALSE);
    }
    return -1;
}

JNIEXPORT void JNICALL Java_com_example_transcenmod_client_TranscenOffscreenOverlay_hide(
        JNIEnv *env, jclass type) {
    (void)env;
    (void)type;
    hide_overlay();
}

static jclass find_overlay_class(JavaVM *vm, JNIEnv *env) {
    jclass cls = (*env)->FindClass(env, "com/example/transcenmod/client/TranscenOffscreenOverlay");
    if (cls) return cls;
    (*env)->ExceptionClear(env);
    jvmtiEnv *ti = NULL;
    if ((*vm)->GetEnv(vm, (void **)&ti, JVMTI_VERSION_1_2) != JNI_OK || !ti) return NULL;
    jclass found = NULL;
    jvmtiFrameInfo frames[32];
    jint frame_count = 0;
    if ((*ti)->GetStackTrace(ti, NULL, 0, 32, frames, &frame_count) == JVMTI_ERROR_NONE) {
        for (jint i = 0; i < frame_count && !found; ++i) {
            jclass decl = NULL;
            if ((*ti)->GetMethodDeclaringClass(ti, frames[i].method, &decl) == JVMTI_ERROR_NONE && decl) {
                char *sig = NULL;
                if ((*ti)->GetClassSignature(ti, decl, &sig, NULL) == JVMTI_ERROR_NONE && sig) {
                    if (!strcmp(sig, "Lcom/example/transcenmod/client/TranscenOffscreenOverlay;")) found = decl;
                    (*ti)->Deallocate(ti, (unsigned char *)sig);
                }
                if (!found) (*env)->DeleteLocalRef(env, decl);
            }
        }
    }
    if (!found) {
        jint count = 0;
        jclass *loaded = NULL;
        if ((*ti)->GetLoadedClasses(ti, &count, &loaded) == JVMTI_ERROR_NONE && loaded) {
            for (jint i = 0; i < count; ++i) {
                if (!found) {
                    char *sig = NULL;
                    if ((*ti)->GetClassSignature(ti, loaded[i], &sig, NULL) == JVMTI_ERROR_NONE && sig) {
                        if (!strcmp(sig, "Lcom/example/transcenmod/client/TranscenOffscreenOverlay;")) found = loaded[i];
                        (*ti)->Deallocate(ti, (unsigned char *)sig);
                    }
                    if (found) continue;
                }
                (*env)->DeleteLocalRef(env, loaded[i]);
            }
            (*ti)->Deallocate(ti, (unsigned char *)loaded);
        }
    }
    (*ti)->DisposeEnvironment(ti);
    return found;
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)reserved;
    JNIEnv *env = NULL;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_8) != JNI_OK || !env) return JNI_ERR;
    jclass cls = find_overlay_class(vm, env);
    if (!cls) return JNI_VERSION_1_8;
    JNINativeMethod methods[3] = {
        {"canPresent", "(JII)Z", (void *)Java_com_example_transcenmod_client_TranscenOffscreenOverlay_canPresent},
        {"present", "(JLjava/nio/ByteBuffer;II)I", (void *)Java_com_example_transcenmod_client_TranscenOffscreenOverlay_present},
        {"hide", "()V", (void *)Java_com_example_transcenmod_client_TranscenOffscreenOverlay_hide}
    };
    jint rc = (*env)->RegisterNatives(env, cls, methods, 3);
    (*env)->DeleteLocalRef(env, cls);
    return rc == JNI_OK ? JNI_VERSION_1_8 : JNI_ERR;
}

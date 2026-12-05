#define _WIN32_WINNT 0x0601
#include <windows.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <math.h>
#include "transcen_uilayer5.h"

#define TUIC5_CLASS L"TranscenUiLayer5Osk"
#define TUIC5_CONFIG_FILE "transcen-uilayer5.cfg"
#define TRANSCEN_ZBID_UIACCESS 2u

typedef HWND (WINAPI *CreateWindowInBandExFn)(DWORD, LPCWSTR, LPCWSTR, DWORD,
    int, int, int, int, HWND, HMENU, HINSTANCE, LPVOID, DWORD, DWORD);
typedef HWND (WINAPI *CreateWindowInBandFn)(DWORD, LPCWSTR, LPCWSTR, DWORD,
    int, int, int, int, HWND, HMENU, HINSTANCE, LPVOID, DWORD);
typedef BOOL (WINAPI *GetWindowBandFn)(HWND, DWORD *);
typedef BOOL (WINAPI *SetWindowBandFn)(HWND, HWND, DWORD);

typedef struct Tuic5Vertex
{
    float x;
    float y;
    float z;
    float invw;
    float u;
    float v;
} Tuic5Vertex;

static HMODULE g_module;
static char g_directory[MAX_PATH];
static char g_mapping_name[160];
static char g_event_name[160];
static Tuic5Header *g_header;
static HANDLE g_mapping;
static HANDLE g_event;
static HANDLE g_game;
static HWND g_window;
static DWORD g_window_band;
static HDC g_memory;
static HBITMAP g_bitmap;
static HGDIOBJ g_previous_bitmap;
static unsigned *g_bits;
static int g_width;
static int g_height;
static int g_origin_x;
static int g_origin_y;
static int g_shown;
static float *g_depth;
static unsigned *g_pixel;
static int g_local;
static volatile LONG g_started;

static int path_join(char *output, size_t capacity, const char *directory, const char *name)
{
    return snprintf(output, capacity, "%s\\%s", directory, name) > 0;
}

static int read_config(void)
{
    char path[MAX_PATH];
    path_join(path, sizeof(path), g_directory, TUIC5_CONFIG_FILE);
    FILE *file = fopen(path, "r");
    if (!file)
    {
        return 0;
    }
    char line[512];
    while (fgets(line, sizeof(line), file))
    {
        char *trim = line;
        while (*trim == ' ' || *trim == '\t')
        {
            trim++;
        }
        char *end = trim + strlen(trim);
        while (end > trim && (end[-1] == '\n' || end[-1] == '\r' || end[-1] == ' '))
        {
            end--;
        }
        *end = 0;
        if (strncmp(trim, "mapping=", 8) == 0)
        {
            strncpy(g_mapping_name, trim + 8, sizeof(g_mapping_name) - 1);
        }
        else if (strncmp(trim, "event=", 6) == 0)
        {
            strncpy(g_event_name, trim + 6, sizeof(g_event_name) - 1);
        }
    }
    fclose(file);
    return g_mapping_name[0] != 0 && g_event_name[0] != 0;
}

static void token_report(unsigned long *uiaccess, unsigned long *integrity)
{
    *uiaccess = 0;
    *integrity = 0;
    HANDLE token = NULL;
    if (!OpenProcessToken(GetCurrentProcess(), TOKEN_QUERY, &token))
    {
        return;
    }
    DWORD returned = 0;
    DWORD value = 0;
    if (GetTokenInformation(token, TokenUIAccess, &value, sizeof(value), &returned))
    {
        *uiaccess = value;
    }
    DWORD size = 0;
    GetTokenInformation(token, TokenIntegrityLevel, NULL, 0, &size);
    if (size)
    {
        TOKEN_MANDATORY_LABEL *label = (TOKEN_MANDATORY_LABEL *)malloc(size);
        if (label)
        {
            if (GetTokenInformation(token, TokenIntegrityLevel, label, size, &returned))
            {
                *integrity = *GetSidSubAuthority(label->Label.Sid,
                    (DWORD)(*GetSidSubAuthorityCount(label->Label.Sid) - 1));
            }
            free(label);
        }
    }
    CloseHandle(token);
}

static LRESULT CALLBACK window_proc(HWND window, UINT message, WPARAM first, LPARAM second)
{
    switch (message)
    {
        case WM_NCHITTEST:
            return HTTRANSPARENT;
        case WM_MOUSEACTIVATE:
            return MA_NOACTIVATE;
        case WM_ERASEBKGND:
            return 1;
        default:
            return DefWindowProcW(window, message, first, second);
    }
}

static int register_class(void)
{
    WNDCLASSEXW type;
    memset(&type, 0, sizeof(type));
    type.cbSize = sizeof(type);
    type.lpfnWndProc = window_proc;
    type.hInstance = g_module;
    type.hCursor = LoadCursor(NULL, IDC_ARROW);
    type.lpszClassName = TUIC5_CLASS;
    if (!RegisterClassExW(&type) && GetLastError() != ERROR_CLASS_ALREADY_EXISTS)
    {
        return 0;
    }
    return 1;
}

static int create_window(void)
{
    if (g_window && IsWindow(g_window))
    {
        return 1;
    }
    if (!register_class())
    {
        return 0;
    }
    DWORD extended = WS_EX_LAYERED | WS_EX_TRANSPARENT | WS_EX_TOOLWINDOW |
        WS_EX_NOACTIVATE | WS_EX_TOPMOST;
    HMODULE user = GetModuleHandleW(L"user32.dll");
    CreateWindowInBandExFn create_in_band_ex = user ?
        (CreateWindowInBandExFn)(void *)GetProcAddress(user, "CreateWindowInBandEx") : NULL;
    CreateWindowInBandFn create_in_band = user ?
        (CreateWindowInBandFn)(void *)GetProcAddress(user, "CreateWindowInBand") : NULL;
    GetWindowBandFn get_band = user ?
        (GetWindowBandFn)(void *)GetProcAddress(user, "GetWindowBand") : NULL;
    SetWindowBandFn set_band = user ?
        (SetWindowBandFn)(void *)GetProcAddress(user, "SetWindowBand") : NULL;

    g_window_band = 0;
    if (create_in_band_ex)
    {
        g_window = create_in_band_ex(extended, TUIC5_CLASS, L"Transcen UIAccess Layer", WS_POPUP,
            0, 0, 1, 1, NULL, NULL, g_module, NULL, TRANSCEN_ZBID_UIACCESS, 0);
    }
    if (!g_window && create_in_band)
    {
        g_window = create_in_band(extended, TUIC5_CLASS, L"Transcen UIAccess Layer", WS_POPUP,
            0, 0, 1, 1, NULL, NULL, g_module, NULL, TRANSCEN_ZBID_UIACCESS);
    }
    if (!g_window)
    {
        g_window = CreateWindowExW(extended, TUIC5_CLASS, L"Transcen UIAccess Layer", WS_POPUP,
            0, 0, 1, 1, NULL, NULL, g_module, NULL);
        if (g_window && set_band)
        {
            set_band(g_window, NULL, TRANSCEN_ZBID_UIACCESS);
        }
    }
    if (!g_window)
    {
        return 0;
    }
    if (get_band)
    {
        get_band(g_window, &g_window_band);
    }
    SetWindowPos(g_window, HWND_TOPMOST, 0, 0, 1, 1, SWP_NOACTIVATE | SWP_NOMOVE | SWP_NOSIZE);
    return 1;
}

static void release_surface(void)
{
    if (g_memory && g_previous_bitmap)
    {
        SelectObject(g_memory, g_previous_bitmap);
        g_previous_bitmap = NULL;
    }
    if (g_bitmap)
    {
        DeleteObject(g_bitmap);
        g_bitmap = NULL;
    }
    if (g_memory)
    {
        DeleteDC(g_memory);
        g_memory = NULL;
    }
    g_bits = NULL;
    g_width = 0;
    g_height = 0;
}

static int prepare_surface(int width, int height)
{
    if (g_bits && g_width == width && g_height == height)
    {
        return 1;
    }
    release_surface();
    g_memory = CreateCompatibleDC(NULL);
    if (!g_memory)
    {
        return 0;
    }
    BITMAPINFO information;
    memset(&information, 0, sizeof(information));
    information.bmiHeader.biSize = sizeof(information.bmiHeader);
    information.bmiHeader.biWidth = width;
    information.bmiHeader.biHeight = -height;
    information.bmiHeader.biPlanes = 1;
    information.bmiHeader.biBitCount = 32;
    information.bmiHeader.biCompression = BI_RGB;
    g_bitmap = CreateDIBSection(g_memory, &information, DIB_RGB_COLORS, (void **)&g_bits, NULL, 0);
    if (!g_bitmap || !g_bits)
    {
        release_surface();
        return 0;
    }
    g_previous_bitmap = SelectObject(g_memory, g_bitmap);
    g_width = width;
    g_height = height;
    return 1;
}

static void clear_all(void)
{
    if (!g_bits)
    {
        return;
    }
    memset(g_bits, 0, (size_t)g_width * (size_t)g_height * 4);
}

static unsigned sample(const unsigned *skin, int width, int height, float u, float v)
{
    if (!skin || width <= 0 || height <= 0)
    {
        return 0;
    }
    int x = (int)floorf(u * (float)width);
    int y = (int)floorf(v * (float)height);
    x %= width;
    y %= height;
    if (x < 0)
    {
        x += width;
    }
    if (y < 0)
    {
        y += height;
    }
    return skin[(size_t)y * (size_t)width + (size_t)x];
}

static int ensure_local(int count)
{
    if (count <= g_local)
    {
        return 1;
    }
    float *depth = (float *)realloc(g_depth, (size_t)count * sizeof(float));
    unsigned *pixel = (unsigned *)realloc(g_pixel, (size_t)count * sizeof(unsigned));
    if (!depth || !pixel)
    {
        free(depth);
        free(pixel);
        g_depth = NULL;
        g_pixel = NULL;
        g_local = 0;
        return 0;
    }
    g_depth = depth;
    g_pixel = pixel;
    g_local = count;
    return 1;
}

static int bounds(const Tuic5Vertex *verts, int count, int width, int height, RECT *box)
{
    float minX = 1e9f;
    float minY = 1e9f;
    float maxX = -1e9f;
    float maxY = -1e9f;
    for (int index = 0; index < count; index++)
    {
        const Tuic5Vertex *vertex = &verts[index];
        if (vertex->x < minX) minX = vertex->x;
        if (vertex->y < minY) minY = vertex->y;
        if (vertex->x > maxX) maxX = vertex->x;
        if (vertex->y > maxY) maxY = vertex->y;
    }
    if (minX > maxX || minY > maxY)
    {
        return 0;
    }
    box->left = (LONG)floorf(minX);
    box->top = (LONG)floorf(minY);
    box->right = (LONG)ceilf(maxX) + 2;
    box->bottom = (LONG)ceilf(maxY) + 2;
    if (box->left < 0) box->left = 0;
    if (box->top < 0) box->top = 0;
    if (box->right > width) box->right = width;
    if (box->bottom > height) box->bottom = height;
    return box->right > box->left && box->bottom > box->top;
}

static void rasterize(const Tuic5Vertex *verts, int count, const unsigned *skin, int skinWidth,
                      int skinHeight, int boxWidth, int boxHeight, int left, int top)
{
    for (int start = 0; start + 2 < count; start += 3)
    {
        const Tuic5Vertex *a = &verts[start];
        const Tuic5Vertex *b = &verts[start + 1];
        const Tuic5Vertex *c = &verts[start + 2];
        float area = (b->x - a->x) * (c->y - a->y) - (c->x - a->x) * (b->y - a->y);
        if (fabsf(area) < 1e-6f)
        {
            continue;
        }
        float inverse = 1.0f / area;
        float minX = a->x < b->x ? a->x : b->x;
        minX = minX < c->x ? minX : c->x;
        float maxX = a->x > b->x ? a->x : b->x;
        maxX = maxX > c->x ? maxX : c->x;
        float minY = a->y < b->y ? a->y : b->y;
        minY = minY < c->y ? minY : c->y;
        float maxY = a->y > b->y ? a->y : b->y;
        maxY = maxY > c->y ? maxY : c->y;
        int x0 = (int)floorf(minX) - left;
        int y0 = (int)floorf(minY) - top;
        int x1 = (int)ceilf(maxX) + 1 - left;
        int y1 = (int)ceilf(maxY) + 1 - top;
        if (x0 < 0) x0 = 0;
        if (y0 < 0) y0 = 0;
        if (x1 > boxWidth) x1 = boxWidth;
        if (y1 > boxHeight) y1 = boxHeight;
        for (int y = y0; y < y1; y++)
        {
            float py = (float)(y + top) + 0.5f;
            for (int x = x0; x < x1; x++)
            {
                float px = (float)(x + left) + 0.5f;
                float e0 = (c->x - b->x) * (py - b->y) - (c->y - b->y) * (px - b->x);
                float e1 = (a->x - c->x) * (py - c->y) - (a->y - c->y) * (px - c->x);
                float e2 = (b->x - a->x) * (py - a->y) - (b->y - a->y) * (px - a->x);
                float w0 = e0 * inverse;
                float w1 = e1 * inverse;
                float w2 = e2 * inverse;
                if (w0 < 0 || w1 < 0 || w2 < 0)
                {
                    continue;
                }
                float reciprocal = w0 * a->invw + w1 * b->invw + w2 * c->invw;
                if (reciprocal <= 1e-7f)
                {
                    continue;
                }
                float perspective = 1.0f / reciprocal;
                float depth = (w0 * a->z * a->invw + w1 * b->z * b->invw +
                    w2 * c->z * c->invw) * perspective;
                int offset = y * boxWidth + x;
                if (depth >= g_depth[offset])
                {
                    continue;
                }
                float u = (w0 * a->u * a->invw + w1 * b->u * b->invw +
                    w2 * c->u * c->invw) * perspective;
                float v = (w0 * a->v * a->invw + w1 * b->v * b->invw +
                    w2 * c->v * c->invw) * perspective;
                unsigned texel = sample(skin, skinWidth, skinHeight, u, v);
                if (((texel >> 24) & 255) <= 25)
                {
                    continue;
                }
                g_depth[offset] = depth;
                g_pixel[offset] = texel;
            }
        }
    }
}

static void draw_figure(const Tuic5Vertex *verts, int count, const unsigned *skin, int skinWidth,
                        int skinHeight)
{
    if (count < 3)
    {
        return;
    }
    RECT box;
    if (!bounds(verts, count, g_width, g_height, &box))
    {
        return;
    }
    int boxWidth = (int)(box.right - box.left);
    int boxHeight = (int)(box.bottom - box.top);
    if (!ensure_local(boxWidth * boxHeight))
    {
        return;
    }
    for (int index = 0; index < boxWidth * boxHeight; index++)
    {
        g_depth[index] = 1.0f;
        g_pixel[index] = 0;
    }
    rasterize(verts, count, skin, skinWidth, skinHeight, boxWidth, boxHeight, (int)box.left,
        (int)box.top);
    for (int y = 0; y < boxHeight; y++)
    {
        for (int x = 0; x < boxWidth; x++)
        {
            int offset = y * boxWidth + x;
            unsigned pixel = g_pixel[offset];
            if (g_depth[offset] >= 1.0f || ((pixel >> 24) & 255) <= 25)
            {
                continue;
            }
            g_bits[(size_t)(box.top + y) * (size_t)g_width + (size_t)(box.left + x)] = pixel;
        }
    }
}

static void hide_layer(void)
{
    if (g_window && g_shown)
    {
        ShowWindow(g_window, SW_HIDE);
        g_shown = 0;
    }
    clear_all();
}

static int present(void)
{
    if (!g_window || !g_bits)
    {
        return 0;
    }
    POINT destination;
    SIZE size;
    destination.x = g_origin_x;
    destination.y = g_origin_y;
    size.cx = g_width;
    size.cy = g_height;
    SetWindowPos(g_window, HWND_TOPMOST, destination.x, destination.y, size.cx, size.cy,
        SWP_NOACTIVATE | SWP_NOOWNERZORDER | SWP_NOREDRAW);
    POINT source = {0, 0};
    BLENDFUNCTION blend;
    blend.BlendOp = AC_SRC_OVER;
    blend.BlendFlags = 0;
    blend.SourceConstantAlpha = 255;
    blend.AlphaFormat = AC_SRC_ALPHA;
    int ok = UpdateLayeredWindow(g_window, NULL, &destination, &size, g_memory, &source, 0,
        &blend, ULW_ALPHA) != 0;
    if (ok)
    {
        ShowWindow(g_window, SW_SHOWNOACTIVATE);
        g_shown = 1;
        MSG message;
        while (PeekMessageW(&message, g_window, 0, 0, PM_REMOVE))
        {
            TranslateMessage(&message);
            DispatchMessageW(&message);
        }
    }
    return ok;
}

struct HideSearch
{
    DWORD process;
    HWND skip;
};

static BOOL CALLBACK hide_callback(HWND window, LPARAM input)
{
    struct HideSearch *search = (struct HideSearch *)input;
    DWORD process = 0;
    GetWindowThreadProcessId(window, &process);
    if (process != search->process || window == search->skip || !IsWindowVisible(window))
    {
        return TRUE;
    }
    ShowWindow(window, SW_HIDE);
    return TRUE;
}

static void hide_host_windows(void)
{
    struct HideSearch search;
    memset(&search, 0, sizeof(search));
    search.process = GetCurrentProcessId();
    search.skip = g_window;
    EnumWindows(hide_callback, (LPARAM)&search);
}

static int snapshot(Tuic5Vertex *verts, int capacity, int *visible, int *width, int *height,
                    int *originX, int *originY, int *count)
{
    for (int attempt = 0; attempt < 16; attempt++)
    {
        LONG first = g_header->sequence;
        if (first & 1)
        {
            Sleep(1);
            continue;
        }
        *visible = g_header->visible;
        *width = g_header->width;
        *height = g_header->height;
        *originX = g_header->originX;
        *originY = g_header->originY;
        *count = g_header->vertexCount;
        if (*count > capacity)
        {
            *count = capacity;
        }
        if (*count > 0)
        {
            memcpy(verts, (const void *)((const unsigned char *)g_header + TUIC5_VERTEX_OFFSET),
                (size_t)(*count) * sizeof(Tuic5Vertex));
        }
        LONG second = g_header->sequence;
        if (first == second)
        {
            return 1;
        }
    }
    return 0;
}

static DWORD WINAPI worker(LPVOID ignored)
{
    (void)ignored;
    if (InterlockedCompareExchange(&g_started, 1, 0) != 0)
    {
        return 0;
    }
    if (!read_config())
    {
        ExitProcess(0);
    }
    g_mapping = OpenFileMappingA(FILE_MAP_ALL_ACCESS, FALSE, g_mapping_name);
    if (!g_mapping)
    {
        ExitProcess(0);
    }
    g_header = (Tuic5Header *)MapViewOfFile(g_mapping, FILE_MAP_ALL_ACCESS, 0, 0,
        TUIC5_MAPPING_BYTES);
    if (!g_header)
    {
        ExitProcess(0);
    }
    int waited = 0;
    while (g_header->magic != (LONG)TUIC5_MAGIC && waited < 5000)
    {
        Sleep(50);
        waited += 50;
    }
    if (g_header->magic != (LONG)TUIC5_MAGIC)
    {
        ExitProcess(0);
    }
    unsigned long uiaccess = 0;
    unsigned long integrity = 0;
    token_report(&uiaccess, &integrity);
    g_header->uiaccess = (LONG)uiaccess;
    g_header->integrity = (LONG)integrity;
    g_header->hostPid = (LONG)GetCurrentProcessId();
    g_header->status = TUIC5_STATUS_MAPPING | TUIC5_STATUS_HOST;
    if (uiaccess)
    {
        g_header->status |= TUIC5_STATUS_UIAACCESS;
    }
    g_event = OpenEventA(SYNCHRONIZE, FALSE, g_event_name);
    if (g_header->gamePid)
    {
        g_game = OpenProcess(SYNCHRONIZE, FALSE, (DWORD)g_header->gamePid);
    }
    if (!create_window())
    {
        g_header->status |= TUIC5_STATUS_ERROR;
        ExitProcess(0);
    }
    g_header->windowLow = (LONG)(UINT_PTR)g_window;
    g_header->windowHigh = (LONG)((UINT_PTR)g_window >> 32);
    g_header->band = (LONG)g_window_band;
    g_header->status |= TUIC5_STATUS_WINDOW | TUIC5_STATUS_LAYERED;
    if (g_window_band == TRANSCEN_ZBID_UIACCESS)
    {
        g_header->status |= TUIC5_STATUS_BAND;
    }
    Tuic5Vertex *verts = (Tuic5Vertex *)malloc((size_t)TUIC5_MAX_VERTICES * sizeof(Tuic5Vertex));
    if (!verts)
    {
        ExitProcess(0);
    }
    unsigned long hostCheck = 0;
    for (;;)
    {
        if (g_event)
        {
            WaitForSingleObject(g_event, 33);
        }
        else
        {
            Sleep(33);
        }
        if (g_header->magic != (LONG)TUIC5_MAGIC)
        {
            break;
        }
        if (g_game && WaitForSingleObject(g_game, 0) == WAIT_OBJECT_0)
        {
            break;
        }
        int visible = 0;
        int width = 0;
        int height = 0;
        int originX = 0;
        int originY = 0;
        int count = 0;
        if (!snapshot(verts, TUIC5_MAX_VERTICES, &visible, &width, &height, &originX, &originY,
            &count))
        {
            continue;
        }
        if (!visible || width <= 0 || height <= 0 || width > 16384 || height > 16384)
        {
            hide_layer();
            g_header->windowVisible = 0;
            g_header->status |= TUIC5_STATUS_HIDDEN;
            continue;
        }
        g_origin_x = originX;
        g_origin_y = originY;
        if (!prepare_surface(width, height))
        {
            continue;
        }
        clear_all();
        if (g_header->skinWidth > 0 && g_header->skinHeight > 0 &&
            g_header->skinWidth <= TUIC5_MAX_SKIN_WIDTH &&
            g_header->skinHeight <= TUIC5_MAX_SKIN_HEIGHT)
        {
            const unsigned *skin = (const unsigned *)((const unsigned char *)g_header +
                TUIC5_SKIN_OFFSET);
            draw_figure(verts, count, skin, g_header->skinWidth, g_header->skinHeight);
        }
        int presented = present();
        g_header->windowVisible = presented ? 1 : 0;
        if (presented)
        {
            g_header->status |= TUIC5_STATUS_FRAME;
            g_header->status &= ~TUIC5_STATUS_HIDDEN;
            InterlockedIncrement((LONG *)&g_header->payloadFrames);
        }
        unsigned long now = GetTickCount();
        if (now - hostCheck > 500)
        {
            hostCheck = now;
            hide_host_windows();
        }
    }
    free(verts);
    if (g_window)
    {
        DestroyWindow(g_window);
        g_window = NULL;
    }
    release_surface();
    if (g_header)
    {
        g_header->windowVisible = 0;
        UnmapViewOfFile(g_header);
        g_header = NULL;
    }
    if (g_mapping)
    {
        CloseHandle(g_mapping);
        g_mapping = NULL;
    }
    if (g_event)
    {
        CloseHandle(g_event);
        g_event = NULL;
    }
    if (g_game)
    {
        CloseHandle(g_game);
        g_game = NULL;
    }
    ExitProcess(0);
    return 0;
}

static DWORD WINAPI delayed_start(LPVOID ignored)
{
    Sleep(150);
    return worker(ignored);
}

BOOL WINAPI DllMain(HINSTANCE instance, DWORD reason, LPVOID reserved)
{
    (void)reserved;
    if (reason == DLL_PROCESS_ATTACH)
    {
        g_module = instance;
        DisableThreadLibraryCalls(instance);
        char module[MAX_PATH];
        if (GetModuleFileNameA(instance, module, MAX_PATH))
        {
            char *slash = strrchr(module, '\\');
            if (slash)
            {
                *slash = 0;
            }
            strncpy(g_directory, module, sizeof(g_directory) - 1);
        }
        HANDLE thread = CreateThread(NULL, 0, delayed_start, NULL, 0, NULL);
        if (thread)
        {
            CloseHandle(thread);
        }
    }
    return TRUE;
}

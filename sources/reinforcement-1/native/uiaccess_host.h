#ifndef TRANSCEN_UIACCESS_HOST_H
#define TRANSCEN_UIACCESS_HOST_H

#define TUIC5_HOST
#include "transcen_uilayer5.h"
#include "uiaccess_authority.h"
#include <shellapi.h>

static SRWLOCK ui_lock = SRWLOCK_INIT;
static HANDLE ui_mapping;
static HANDLE ui_event;
static Tuic5Header *ui_header;
static char ui_mapping_name[160];
static char ui_event_name[160];
static int ui_skin_revision;

static HWND ui_pick_game_window(HWND preferred)
{
    if (preferred && IsWindow(preferred))
    {
        DWORD pid = 0;
        GetWindowThreadProcessId(preferred, &pid);
        if (pid == GetCurrentProcessId()) return preferred;
    }
    return tdo_resolve_target_hwnd();
}

static int ui_elevated(void)
{
    HANDLE token = NULL;
    if (!OpenProcessToken(GetCurrentProcess(), TOKEN_QUERY, &token)) return 0;
    TOKEN_ELEVATION elevation;
    DWORD returned = 0;
    int elevated = 0;
    if (GetTokenInformation(token, TokenElevation, &elevation, sizeof(elevation), &returned))
    {
        elevated = elevation.TokenIsElevated != 0;
    }
    CloseHandle(token);
    return elevated;
}

static void ui_write_config(const WCHAR *path, const char *mapping, const char *event)
{
    if (!path) return;
    FILE *file = _wfopen(path, L"w");
    if (!file) return;
    fprintf(file, "mapping=%s\n", mapping);
    fprintf(file, "event=%s\n", event);
    fclose(file);
}

static int ui_client_origin(HWND window, int *originX, int *originY)
{
    RECT client;
    POINT corner;
    if (!window || !GetClientRect(window, &client)) return 0;
    corner.x = client.left;
    corner.y = client.top;
    if (!ClientToScreen(window, &corner)) return 0;
    *originX = corner.x;
    *originY = corner.y;
    return client.right > client.left && client.bottom > client.top;
}

static int ui_visible(HWND window)
{

    return window && IsWindow(window) && IsWindowVisible(window) && !IsIconic(window);
}

static int ui_launch(const WCHAR *injector, const WCHAR *payload, const WCHAR *arguments, int elevated, int *code)
{
    *code = -1;
    if (!injector || !payload) return 0;
    if (!reinforce2_verify_file_digest(injector, uiaccess_injector_digest)) return 0;
    if (!reinforce2_verify_file_digest(payload, uiaccess_payload_digest)) return 0;
    if (elevated)
    {
        WCHAR command[4096];
        _snwprintf(command, 4095, L"\"%ls\" %ls", injector, arguments);
        command[4095] = 0;
        DWORD value = (DWORD)-1;
        if (!reinforce2_spawn_uiaccess_injector(injector, command, uiaccess_injector_digest, &value))
        {
            return 0;
        }
        *code = (int)value;
        return 1;
    }
    SHELLEXECUTEINFOW execute;
    memset(&execute, 0, sizeof(execute));
    execute.cbSize = sizeof(execute);
    execute.fMask = SEE_MASK_NOCLOSEPROCESS | SEE_MASK_FLAG_NO_UI;
    execute.lpVerb = L"runas";
    execute.lpFile = injector;
    execute.lpParameters = arguments;
    execute.nShow = SW_HIDE;
    if (!ShellExecuteExW(&execute)) return 0;
    if (execute.hProcess)
    {
        WaitForSingleObject(execute.hProcess, 30000);
        DWORD value = (DWORD)-1;
        GetExitCodeProcess(execute.hProcess, &value);
        *code = (int)value;
        CloseHandle(execute.hProcess);
    }
    return 1;
}

static jboolean JNICALL transcen_native_uiaccess_start(JNIEnv *env, jclass self, jlong owner_window,
    jstring injectorPath, jstring payloadPath, jstring configPath)
{
    (void)self;
    if (!transcen_permit(env))
    {
        transcen_throw(env, "java/lang/SecurityException", "Foreign UIAccess layer start");
        return JNI_FALSE;
    }
    wchar_t *injector = transcen_copy_jstring_wide(env, injectorPath, 16384);
    wchar_t *payload = transcen_copy_jstring_wide(env, payloadPath, 16384);
    wchar_t *config = transcen_copy_jstring_wide(env, configPath, 16384);
    if (!injector || !payload || !config)
    {
        if (injector) HeapFree(GetProcessHeap(), 0, injector);
        if (payload) HeapFree(GetProcessHeap(), 0, payload);
        if (config) HeapFree(GetProcessHeap(), 0, config);
        return JNI_FALSE;
    }
    int created = 0;
    AcquireSRWLockExclusive(&ui_lock);
    if (!ui_header)
    {
        tuic5_names(ui_mapping_name, ui_event_name, sizeof(ui_mapping_name),
            (unsigned long)GetCurrentProcessId());
        ui_mapping = tuic5_create(ui_mapping_name, &ui_header);
        if (ui_mapping && ui_header)
        {
            memset(ui_header, 0, sizeof(*ui_header));
            ui_header->magic = (LONG)TUIC5_MAGIC;
            ui_header->version = TUIC5_VERSION;
            ui_header->gamePid = (LONG)GetCurrentProcessId();
            ui_header->gameWindow = (LONG)(UINT_PTR)ui_pick_game_window((HWND)(intptr_t)owner_window);
            ui_event = CreateEventA(NULL, FALSE, FALSE, ui_event_name);
            ui_write_config(config, ui_mapping_name, ui_event_name);
            created = 1;
        }
    }
    int ok = ui_header != NULL;
    ReleaseSRWLockExclusive(&ui_lock);
    if (created)
    {
        WCHAR wideMapping[256];
        WCHAR wideEvent[256];
        MultiByteToWideChar(CP_ACP, 0, ui_mapping_name, -1, wideMapping, 256);
        MultiByteToWideChar(CP_ACP, 0, ui_event_name, -1, wideEvent, 256);
        WCHAR arguments[4096];
        _snwprintf(arguments, 4095, L"--payload \"%ls\" --mapping \"%ls\" --event \"%ls\"",
            payload, wideMapping, wideEvent);
        arguments[4095] = 0;
        int code = -1;
        int elevated = ui_elevated();
        if (ui_launch(injector, payload, arguments, elevated, &code))
        {
            DWORD deadline = GetTickCount() + 15000;
            while (GetTickCount() < deadline)
            {
                if ((ui_header->status & TUIC5_STATUS_WINDOW) != 0) break;
                Sleep(50);
            }
        }
        ok = (ui_header->status & TUIC5_STATUS_WINDOW) != 0;
        if (ok)
        {
            fprintf(stderr, "[transcen-uiaccess] Super-layer ready uiaccess=%ld band=%ld status=0x%lx hostPid=%ld\n",
                (long)ui_header->uiaccess, (long)ui_header->band, (unsigned long)ui_header->status,
                (long)ui_header->hostPid);
        }
    }
    HeapFree(GetProcessHeap(), 0, injector);
    HeapFree(GetProcessHeap(), 0, payload);
    HeapFree(GetProcessHeap(), 0, config);
    return ok ? JNI_TRUE : JNI_FALSE;
}

static jint JNICALL transcen_native_uiaccess_update(JNIEnv *env, jclass self, jlong owner_window,
    jint width, jint height, jfloatArray vertices, jintArray skin, jint skinWidth,
    jint skinHeight, jint skinRevision)
{
    (void)self;
    if (!transcen_permit(env))
    {
        transcen_throw(env, "java/lang/SecurityException", "Foreign UIAccess layer update");
        return 0;
    }
    AcquireSRWLockExclusive(&ui_lock);
    Tuic5Header *header = ui_header;
    HANDLE event = ui_event;
    if (!header)
    {
        ReleaseSRWLockExclusive(&ui_lock);
        return 0;
    }
    HWND window = ui_pick_game_window((HWND)(intptr_t)owner_window);
    if (window) header->gameWindow = (LONG)(UINT_PTR)window;
    int originX = 0;
    int originY = 0;
    if (!ui_client_origin(window, &originX, &originY))
    {
        originX = 0;
        originY = 0;
    }
    int visible = ui_visible(window);
    jsize length = vertices ? (*env)->GetArrayLength(env, vertices) : 0;
    int count = (int)(length / 6);
    jfloat *values = count > 0 ? (*env)->GetFloatArrayElements(env, vertices, NULL) : NULL;
    jint *skinValues = NULL;
    jsize skinLength = skin ? (*env)->GetArrayLength(env, skin) : 0;
    if (skin && skinRevision != ui_skin_revision && skinWidth > 0 && skinHeight > 0 &&
        skinLength >= (jsize)(skinWidth * skinHeight))
    {
        skinValues = (*env)->GetIntArrayElements(env, skin, NULL);
    }
    int written = tuic5_write_frame(header, visible, (int)width, (int)height, originX, originY,
        values, count, (const int *)skinValues, (int)skinWidth, (int)skinHeight,
        (int)skinRevision, 0);
    if (skinValues)
    {
        (*env)->ReleaseIntArrayElements(env, skin, skinValues, JNI_ABORT);
        ui_skin_revision = skinRevision;
    }
    if (values)
    {
        (*env)->ReleaseFloatArrayElements(env, vertices, values, JNI_ABORT);
    }
    if (event) SetEvent(event);
    ReleaseSRWLockExclusive(&ui_lock);
    return written;
}

static void JNICALL transcen_native_uiaccess_hide(JNIEnv *env, jclass self)
{
    (void)self;
    if (!transcen_permit(env))
    {
        transcen_throw(env, "java/lang/SecurityException", "Foreign UIAccess layer hide");
        return;
    }
    AcquireSRWLockExclusive(&ui_lock);
    if (ui_header) ui_header->visible = 0;
    if (ui_event) SetEvent(ui_event);
    ReleaseSRWLockExclusive(&ui_lock);
}

static void JNICALL transcen_native_uiaccess_close(JNIEnv *env, jclass self)
{
    (void)self;
    if (!transcen_permit(env))
    {
        transcen_throw(env, "java/lang/SecurityException", "Foreign UIAccess layer close");
        return;
    }
    AcquireSRWLockExclusive(&ui_lock);
    if (ui_header)
    {
        ui_header->visible = 0;
        ui_header->magic = 0;
    }
    if (ui_event) SetEvent(ui_event);
    if (ui_header)
    {
        UnmapViewOfFile(ui_header);
        ui_header = NULL;
    }
    if (ui_mapping)
    {
        CloseHandle(ui_mapping);
        ui_mapping = NULL;
    }
    if (ui_event)
    {
        CloseHandle(ui_event);
        ui_event = NULL;
    }
    ReleaseSRWLockExclusive(&ui_lock);
}

#endif

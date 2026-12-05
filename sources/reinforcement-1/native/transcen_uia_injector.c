#define _WIN32_WINNT 0x0601
#include <windows.h>
#include <tlhelp32.h>
#include <psapi.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <wchar.h>
#include "transcen_uilayer5.h"

static const WCHAR *base_name(const WCHAR *path)
{
    const WCHAR *slash = wcsrchr(path, L'\\');
    return slash ? slash + 1 : path;
}

static int module_loaded(DWORD pid, const WCHAR *module)
{
    HANDLE process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION | PROCESS_VM_READ, FALSE, pid);
    if (!process)
    {
        return 0;
    }
    HMODULE modules[1024];
    DWORD needed = 0;
    int found = 0;
    if (EnumProcessModulesEx(process, modules, sizeof(modules), &needed, LIST_MODULES_ALL))
    {
        DWORD count = needed / sizeof(HMODULE);
        if (count > 1024)
        {
            count = 1024;
        }
        for (DWORD index = 0; index < count && !found; index++)
        {
            WCHAR name[MAX_PATH];
            if (GetModuleFileNameExW(process, modules[index], name, MAX_PATH))
            {
                found = _wcsicmp(base_name(name), module) == 0;
            }
        }
    }
    CloseHandle(process);
    return found;
}

static int is_osk(const WCHAR *image)
{
    const WCHAR *slash = wcsrchr(image, L'\\');
    return _wcsicmp(slash ? slash + 1 : image, L"osk.exe") == 0;
}

static void drop_stale_hosts(const WCHAR *payload)
{
    HANDLE snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    if (snapshot == INVALID_HANDLE_VALUE)
    {
        return;
    }
    PROCESSENTRY32W entry;
    memset(&entry, 0, sizeof(entry));
    entry.dwSize = sizeof(entry);
    DWORD self = GetCurrentProcessId();
    if (Process32FirstW(snapshot, &entry))
    {
        do
        {
            if (entry.th32ProcessID == self || !is_osk(entry.szExeFile) ||
                !module_loaded(entry.th32ProcessID, payload))
            {
                continue;
            }
            HANDLE process = OpenProcess(PROCESS_TERMINATE, FALSE, entry.th32ProcessID);
            if (process)
            {
                TerminateProcess(process, 0);
                CloseHandle(process);
            }
        }
        while (Process32NextW(snapshot, &entry));
    }
    CloseHandle(snapshot);
}

static DWORD find_osk_host(DWORD preferred)
{
    if (preferred)
    {
        HANDLE process = OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, FALSE, preferred);
        if (process)
        {
            WCHAR image[MAX_PATH];
            DWORD size = MAX_PATH;
            int osk = QueryFullProcessImageNameW(process, 0, image, &size) && is_osk(image);
            CloseHandle(process);
            if (osk)
            {
                return preferred;
            }
        }
    }
    HANDLE snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    if (snapshot == INVALID_HANDLE_VALUE)
    {
        return 0;
    }
    PROCESSENTRY32W entry;
    memset(&entry, 0, sizeof(entry));
    entry.dwSize = sizeof(entry);
    DWORD found = 0;
    if (Process32FirstW(snapshot, &entry))
    {
        do
        {
            if (is_osk(entry.szExeFile))
            {
                found = entry.th32ProcessID;
                break;
            }
        }
        while (Process32NextW(snapshot, &entry));
    }
    CloseHandle(snapshot);
    return found;
}

static DWORD parent_process(void)
{
    HANDLE snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    if (snapshot == INVALID_HANDLE_VALUE)
    {
        return 0;
    }
    PROCESSENTRY32W entry;
    memset(&entry, 0, sizeof(entry));
    entry.dwSize = sizeof(entry);
    DWORD self = GetCurrentProcessId();
    DWORD parent = 0;
    if (Process32FirstW(snapshot, &entry))
    {
        do
        {
            if (entry.th32ProcessID == self)
            {
                parent = entry.th32ParentProcessID;
                break;
            }
        }
        while (Process32NextW(snapshot, &entry));
    }
    CloseHandle(snapshot);
    return parent;
}

static BOOL CALLBACK restore_window(HWND window, LPARAM data)
{
    DWORD owner = 0;
    GetWindowThreadProcessId(window, &owner);
    if (owner != (DWORD)data || !IsWindowVisible(window) || GetWindow(window, GW_OWNER))
    {
        return TRUE;
    }
    if (IsIconic(window))
    {
        ShowWindow(window, SW_RESTORE);
    }
    SetForegroundWindow(window);
    return FALSE;
}

static void restore_owner(void)
{
    DWORD parent = parent_process();
    if (parent)
    {
        EnumWindows(restore_window, (LPARAM)parent);
    }
}

static int launch_shell(WCHAR *path, DWORD *pid)
{
    SHELLEXECUTEINFOW execute;
    memset(&execute, 0, sizeof(execute));
    execute.cbSize = sizeof(execute);
    execute.fMask = SEE_MASK_NOCLOSEPROCESS | SEE_MASK_FLAG_NO_UI;
    execute.lpFile = path;
    execute.nShow = SW_SHOWMINNOACTIVE;
    if (!ShellExecuteExW(&execute))
    {
        return 0;
    }
    if (execute.hProcess)
    {
        WaitForInputIdle(execute.hProcess, 4000);
        *pid = GetProcessId(execute.hProcess);
        CloseHandle(execute.hProcess);
    }
    return 1;
}

static int remote_load(HANDLE process, const WCHAR *path, DWORD *base)
{
    size_t bytes = (wcslen(path) + 1) * sizeof(WCHAR);
    void *remote = VirtualAllocEx(process, NULL, bytes, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    if (!remote)
    {
        return 0;
    }
    if (!WriteProcessMemory(process, remote, path, bytes, NULL))
    {
        VirtualFreeEx(process, remote, 0, MEM_RELEASE);
        return 0;
    }
    HMODULE kernel = GetModuleHandleW(L"kernel32.dll");
    FARPROC load = GetProcAddress(kernel, "LoadLibraryW");
    HANDLE thread = CreateRemoteThread(process, NULL, 0, (LPTHREAD_START_ROUTINE)load, remote, 0,
        NULL);
    int ok = 0;
    *base = 0;
    if (thread)
    {
        WaitForSingleObject(thread, 10000);
        DWORD exit = 0;
        GetExitCodeThread(thread, &exit);
        *base = exit;
        CloseHandle(thread);
        ok = exit != 0;
    }
    VirtualFreeEx(process, remote, 0, MEM_RELEASE);
    return ok;
}

static int remote_load_apc(HANDLE process, DWORD pid, const WCHAR *path, const WCHAR *payload)
{
    size_t bytes = (wcslen(path) + 1) * sizeof(WCHAR);
    void *remote = VirtualAllocEx(process, NULL, bytes, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    if (!remote || !WriteProcessMemory(process, remote, path, bytes, NULL))
    {
        if (remote)
        {
            VirtualFreeEx(process, remote, 0, MEM_RELEASE);
        }
        return 0;
    }
    HMODULE kernel = GetModuleHandleW(L"kernel32.dll");
    FARPROC load = GetProcAddress(kernel, "LoadLibraryW");
    HANDLE snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPTHREAD, 0);
    if (snapshot != INVALID_HANDLE_VALUE)
    {
        THREADENTRY32 entry;
        memset(&entry, 0, sizeof(entry));
        entry.dwSize = sizeof(entry);
        if (Thread32First(snapshot, &entry))
        {
            do
            {
                if (entry.th32OwnerProcessID != pid)
                {
                    continue;
                }
                HANDLE thread = OpenThread(THREAD_SET_CONTEXT, FALSE, entry.th32ThreadID);
                if (thread)
                {
                    QueueUserAPC((PAPCFUNC)load, thread, (ULONG_PTR)remote);
                    CloseHandle(thread);
                }
            }
            while (Thread32Next(snapshot, &entry));
        }
        CloseHandle(snapshot);
    }
    int loaded = 0;
    for (int attempt = 0; attempt < 40 && !loaded; attempt++)
    {
        Sleep(100);
        loaded = module_loaded(pid, payload);
    }
    if (!loaded)
    {
        VirtualFreeEx(process, remote, 0, MEM_RELEASE);
    }
    return loaded;
}

static int wait_handshake(const WCHAR *mapping, int timeout)
{
    HANDLE handle = OpenFileMappingW(FILE_MAP_ALL_ACCESS, FALSE, mapping);
    Tuic5Header *header = NULL;
    if (handle)
    {
        header = (Tuic5Header *)MapViewOfFile(handle, FILE_MAP_ALL_ACCESS, 0, 0,
            TUIC5_MAPPING_BYTES);
    }
    int ok = 0;
    int waited = 0;
    while (waited < timeout)
    {
        if (header && (header->status & TUIC5_STATUS_WINDOW) != 0)
        {
            ok = 1;
            break;
        }
        Sleep(100);
        waited += 100;
    }
    if (header)
    {
        UnmapViewOfFile(header);
    }
    if (handle)
    {
        CloseHandle(handle);
    }
    return ok;
}

int wmain(int argc, WCHAR **argv)
{
    const WCHAR *payload = NULL;
    const WCHAR *mapping = NULL;
    for (int index = 1; index + 1 < argc; index += 2)
    {
        if (_wcsicmp(argv[index], L"--payload") == 0)
        {
            payload = argv[index + 1];
        }
        else if (_wcsicmp(argv[index], L"--mapping") == 0)
        {
            mapping = argv[index + 1];
        }
    }
    if (!payload || !mapping)
    {
        return 64;
    }
    drop_stale_hosts(base_name(payload));
    WCHAR host[MAX_PATH];
    GetSystemDirectoryW(host, MAX_PATH);
    wcscat_s(host, MAX_PATH, L"\\osk.exe");
    DWORD launched = 0;
    launch_shell(host, &launched);
    DWORD pid = find_osk_host(launched);
    if (!pid)
    {
        return 12;
    }
    HANDLE process = OpenProcess(PROCESS_CREATE_THREAD | PROCESS_VM_OPERATION | PROCESS_VM_WRITE |
        PROCESS_QUERY_INFORMATION | PROCESS_QUERY_LIMITED_INFORMATION | PROCESS_VM_READ, FALSE, pid);
    if (!process)
    {
        return 13;
    }
    DWORD base = 0;
    if (!remote_load(process, payload, &base) &&
        !remote_load_apc(process, pid, payload, base_name(payload)))
    {
        CloseHandle(process);
        return 14;
    }
    CloseHandle(process);
    if (!wait_handshake(mapping, 12000))
    {
        return 15;
    }
    restore_owner();
    return 0;
}

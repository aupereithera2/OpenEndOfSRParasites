#define COBJMACROS
#define INITGUID
#include <windows.h>
#include <d3d11.h>
#include <dxgi1_2.h>
#include <d3dcompiler.h>
#include <jni.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#ifndef WS_EX_NOREDIRECTIONBITMAP
#define WS_EX_NOREDIRECTIONBITMAP 0x00200000L
#endif

#ifndef D3D11_CREATE_DEVICE_BGRA_SUPPORT
#define D3D11_CREATE_DEVICE_BGRA_SUPPORT 0x20
#endif

DEFINE_GUID(IID_TrsIDXGIFactory2, 0x50c83a1c, 0xe072, 0x4c48, 0x87, 0xb0, 0x36, 0x30, 0xfa, 0x36, 0xa6, 0xd0);
DEFINE_GUID(IID_TrsIDCompositionDevice, 0xc37ea93a, 0xe7aa, 0x450d, 0xb1, 0x6f, 0x97, 0x46, 0xcb, 0x04, 0x07, 0xf3);

typedef HRESULT (WINAPI *DCompCreateDeviceFn)(IDXGIDevice *, REFIID, void **);
typedef HRESULT (WINAPI *D3DCompileFn)(LPCVOID, SIZE_T, LPCSTR, const D3D_SHADER_MACRO *,
        ID3DInclude *, LPCSTR, LPCSTR, UINT, UINT, ID3DBlob **, ID3DBlob **);

#define RELEASE_COM(ptr) \
    do { \
        if (ptr) { \
            (ptr)->lpVtbl->Release(ptr); \
            ptr = NULL; \
        } \
    } while (0)

#define WATCHDOG_TIMER_ID 1
#define STALE_FRAME_MS 3000u

static const WCHAR D3D_CLASS_NAME[] = L"TranscenZombieD3DOverlay";

static CRITICAL_SECTION g_lock;
static LONG g_lock_ready;
static SRWLOCK g_lock_init = SRWLOCK_INIT;

static HMODULE g_dcomp_mod;
static HMODULE g_compiler_mod;
static DCompCreateDeviceFn p_dcomp_create;
static D3DCompileFn p_d3d_compile;

static ID3D11Device *g_device;
static ID3D11DeviceContext *g_context;
static ID3D11VertexShader *g_vs;
static ID3D11PixelShader *g_ps_dcomp;
static ID3D11PixelShader *g_ps_colorkey;
static ID3D11InputLayout *g_layout;
static ID3D11SamplerState *g_sampler;
static ID3D11RasterizerState *g_rasterizer;
static ID3D11DepthStencilState *g_depth_state;
static ID3D11Buffer *g_vertex_buffer;
static int g_vertex_capacity;

static ID3D11Texture2D *g_skin_tex;
static ID3D11ShaderResourceView *g_skin_srv;
static int g_skin_revision = -1;
static int g_skin_w;
static int g_skin_h;

static int g_use_dcomp;
static void *g_dcomp_dev;
static void *g_dcomp_target;
static void *g_dcomp_visual;
static IDXGISwapChain1 *g_swap1;
static IDXGISwapChain *g_swap;
static ID3D11RenderTargetView *g_rtv;
static ID3D11Texture2D *g_depth_tex;
static ID3D11DepthStencilView *g_dsv;
static int g_swap_w;
static int g_swap_h;

static HWND g_owner;
static HWND g_overlay;
static ATOM g_atom;
static int g_visible;
static ULONGLONG g_last_frame_tick;

static void ensure_lock(void) {
    if (InterlockedCompareExchange(&g_lock_ready, 0, 0) == 2) return;
    AcquireSRWLockExclusive(&g_lock_init);
    if (g_lock_ready == 0) {
        InitializeCriticalSection(&g_lock);
        InterlockedExchange(&g_lock_ready, 2);
    }
    ReleaseSRWLockExclusive(&g_lock_init);
}

static void *com_slot(void *obj, int idx) {
    return ((void ***)obj)[0][idx];
}

static void com_release_raw(void **obj) {
    if (obj && *obj) {
        ((ULONG (STDMETHODCALLTYPE *)(void *))com_slot(*obj, 2))(*obj);
        *obj = NULL;
    }
}

static int is_game_visible(HWND owner) {

    return owner && IsWindow(owner) && IsWindowVisible(owner) && !IsIconic(owner);
}

static int query_owner_client(HWND owner, POINT *pos, SIZE *sz) {
    RECT client;
    if (!is_game_visible(owner) || !GetClientRect(owner, &client)) return 0;
    pos->x = client.left;
    pos->y = client.top;
    if (!ClientToScreen(owner, pos)) return 0;
    sz->cx = client.right - client.left;
    sz->cy = client.bottom - client.top;
    return sz->cx > 0 && sz->cy > 0;
}

static void hide_window_internal(void) {
    if (g_overlay && IsWindow(g_overlay)) {
        KillTimer(g_overlay, WATCHDOG_TIMER_ID);
        ShowWindow(g_overlay, SW_HIDE);
    }
    g_visible = 0;
}

static LRESULT CALLBACK overlay_wnd_proc(HWND hwnd, UINT msg, WPARAM wparam, LPARAM lparam) {
    switch (msg) {
        case WM_NCHITTEST:
            return HTTRANSPARENT;
        case WM_MOUSEACTIVATE:
            return MA_NOACTIVATE;
        case WM_ERASEBKGND:
            return 1;
        case WM_TIMER:
            if (wparam == WATCHDOG_TIMER_ID) {
                ensure_lock();
                EnterCriticalSection(&g_lock);
                HWND owner = g_owner;
                POINT pos;
                SIZE sz;
                ULONGLONG now = GetTickCount64();
                if (!owner || !is_game_visible(owner) ||
                        (g_last_frame_tick != 0 && now - g_last_frame_tick > STALE_FRAME_MS)) {
                    hide_window_internal();
                } else if (g_visible && g_overlay && query_owner_client(owner, &pos, &sz)) {
                    SetWindowPos(g_overlay, HWND_TOPMOST, pos.x, pos.y, sz.cx, sz.cy,
                            SWP_NOACTIVATE | SWP_NOOWNERZORDER | SWP_NOREDRAW);
                }
                LeaveCriticalSection(&g_lock);
                return 0;
            }
            break;
        default:
            break;
    }
    return DefWindowProcW(hwnd, msg, wparam, lparam);
}

static void pump_overlay(HWND hwnd) {
    MSG msg;
    while (hwnd && PeekMessageW(&msg, hwnd, 0, 0, PM_REMOVE)) {
        TranslateMessage(&msg);
        DispatchMessageW(&msg);
    }
}

static void release_swap_resources(void) {
    if (g_context) {
        ID3D11DeviceContext_OMSetRenderTargets(g_context, 0, NULL, NULL);
    }
    RELEASE_COM(g_rtv);
    RELEASE_COM(g_dsv);
    RELEASE_COM(g_depth_tex);
    RELEASE_COM(g_swap1);
    RELEASE_COM(g_swap);
    com_release_raw(&g_dcomp_visual);
    com_release_raw(&g_dcomp_target);
    com_release_raw(&g_dcomp_dev);
    g_swap_w = 0;
    g_swap_h = 0;
}

static void destroy_overlay_window(void) {
    release_swap_resources();
    if (g_overlay && IsWindow(g_overlay)) {
        KillTimer(g_overlay, WATCHDOG_TIMER_ID);
        DestroyWindow(g_overlay);
    }
    g_overlay = NULL;
    g_visible = 0;
    g_use_dcomp = 0;
}

static void release_d3d_device(void) {
    if (g_context) {
        ID3D11DeviceContext_ClearState(g_context);
        ID3D11DeviceContext_Flush(g_context);
    }
    destroy_overlay_window();
    RELEASE_COM(g_vertex_buffer);
    RELEASE_COM(g_skin_srv);
    RELEASE_COM(g_skin_tex);
    RELEASE_COM(g_vs);
    RELEASE_COM(g_ps_dcomp);
    RELEASE_COM(g_ps_colorkey);
    RELEASE_COM(g_layout);
    RELEASE_COM(g_sampler);
    RELEASE_COM(g_rasterizer);
    RELEASE_COM(g_depth_state);
    RELEASE_COM(g_context);
    RELEASE_COM(g_device);
    g_vertex_capacity = 0;
    g_skin_revision = -1;
    g_skin_w = 0;
    g_skin_h = 0;
}

static int ensure_shaders(void) {
    if (g_vs && g_ps_dcomp && g_ps_colorkey && g_layout) return 1;
    if (!g_compiler_mod) g_compiler_mod = LoadLibraryW(L"d3dcompiler_47.dll");
    if (g_compiler_mod && !p_d3d_compile) {
        p_d3d_compile = (D3DCompileFn)(void *)GetProcAddress(g_compiler_mod, "D3DCompile");
    }
    if (!p_d3d_compile) return 0;

    static const char hlsl[] =
        "struct I { float4 p : POSITION; float2 t : TEXCOORD0; };\n"
        "struct O { float4 p : SV_POSITION; float2 t : TEXCOORD0; };\n"
        "O vsMain(I i) { O o; o.p = i.p; o.t = i.t; return o; }\n"
        "Texture2D skin : register(t0); SamplerState samp : register(s0);\n"
        "float4 psPremul(O i) : SV_TARGET {\n"
        "    float4 c = skin.Sample(samp, i.t);\n"
        "    clip(c.a - 0.1);\n"
        "    return float4(c.rgb * c.a, c.a);\n"
        "}\n"
        "float4 psColorKey(O i) : SV_TARGET {\n"
        "    float4 c = skin.Sample(samp, i.t);\n"
        "    clip(c.a - 0.1);\n"
        "    return c;\n"
        "}\n";

    ID3DBlob *vsb = NULL, *ps1b = NULL, *ps2b = NULL, *err = NULL;
    HRESULT hr = p_d3d_compile(hlsl, sizeof(hlsl) - 1, "transcen_d3d", NULL, NULL,
            "vsMain", "vs_4_0", D3DCOMPILE_ENABLE_STRICTNESS, 0, &vsb, &err);
    RELEASE_COM(err);
    if (FAILED(hr) || !vsb) return 0;

    hr = p_d3d_compile(hlsl, sizeof(hlsl) - 1, "transcen_d3d", NULL, NULL,
            "psPremul", "ps_4_0", D3DCOMPILE_ENABLE_STRICTNESS, 0, &ps1b, &err);
    RELEASE_COM(err);
    if (FAILED(hr) || !ps1b) { RELEASE_COM(vsb); return 0; }

    hr = p_d3d_compile(hlsl, sizeof(hlsl) - 1, "transcen_d3d", NULL, NULL,
            "psColorKey", "ps_4_0", D3DCOMPILE_ENABLE_STRICTNESS, 0, &ps2b, &err);
    RELEASE_COM(err);
    if (FAILED(hr) || !ps2b) { RELEASE_COM(vsb); RELEASE_COM(ps1b); return 0; }

    hr = ID3D11Device_CreateVertexShader(g_device,
            vsb->lpVtbl->GetBufferPointer(vsb), vsb->lpVtbl->GetBufferSize(vsb), NULL, &g_vs);
    if (SUCCEEDED(hr)) {
        hr = ID3D11Device_CreatePixelShader(g_device,
                ps1b->lpVtbl->GetBufferPointer(ps1b), ps1b->lpVtbl->GetBufferSize(ps1b), NULL, &g_ps_dcomp);
    }
    if (SUCCEEDED(hr)) {
        hr = ID3D11Device_CreatePixelShader(g_device,
                ps2b->lpVtbl->GetBufferPointer(ps2b), ps2b->lpVtbl->GetBufferSize(ps2b), NULL, &g_ps_colorkey);
    }
    if (SUCCEEDED(hr)) {
        D3D11_INPUT_ELEMENT_DESC elems[] = {
            {"POSITION", 0, DXGI_FORMAT_R32G32B32A32_FLOAT, 0, 0, D3D11_INPUT_PER_VERTEX_DATA, 0},
            {"TEXCOORD", 0, DXGI_FORMAT_R32G32_FLOAT, 0, 16, D3D11_INPUT_PER_VERTEX_DATA, 0}
        };
        hr = ID3D11Device_CreateInputLayout(g_device, elems, 2,
                vsb->lpVtbl->GetBufferPointer(vsb), vsb->lpVtbl->GetBufferSize(vsb), &g_layout);
    }
    RELEASE_COM(vsb);
    RELEASE_COM(ps1b);
    RELEASE_COM(ps2b);
    return SUCCEEDED(hr) && g_vs && g_ps_dcomp && g_ps_colorkey && g_layout;
}

static int ensure_device(void) {
    if (g_device && g_context && g_layout) return 1;
    D3D_FEATURE_LEVEL level = D3D_FEATURE_LEVEL_11_0;
    HRESULT hr = D3D11CreateDevice(NULL, D3D_DRIVER_TYPE_HARDWARE, NULL,
            D3D11_CREATE_DEVICE_BGRA_SUPPORT, NULL, 0, D3D11_SDK_VERSION,
            &g_device, &level, &g_context);
    if (FAILED(hr)) {
        hr = D3D11CreateDevice(NULL, D3D_DRIVER_TYPE_WARP, NULL,
                D3D11_CREATE_DEVICE_BGRA_SUPPORT, NULL, 0, D3D11_SDK_VERSION,
                &g_device, &level, &g_context);
    }
    if (FAILED(hr) || !g_device || !g_context || !ensure_shaders()) {
        release_d3d_device();
        return 0;
    }
    D3D11_SAMPLER_DESC samp;
    memset(&samp, 0, sizeof(samp));
    samp.Filter = D3D11_FILTER_MIN_MAG_MIP_POINT;
    samp.AddressU = samp.AddressV = samp.AddressW = D3D11_TEXTURE_ADDRESS_CLAMP;
    samp.MaxLOD = D3D11_FLOAT32_MAX;
    hr = ID3D11Device_CreateSamplerState(g_device, &samp, &g_sampler);
    if (SUCCEEDED(hr)) {
        D3D11_RASTERIZER_DESC rast;
        memset(&rast, 0, sizeof(rast));
        rast.FillMode = D3D11_FILL_SOLID;
        rast.CullMode = D3D11_CULL_NONE;
        rast.DepthClipEnable = TRUE;
        hr = ID3D11Device_CreateRasterizerState(g_device, &rast, &g_rasterizer);
    }
    if (SUCCEEDED(hr)) {
        D3D11_DEPTH_STENCIL_DESC ds;
        memset(&ds, 0, sizeof(ds));
        ds.DepthEnable = TRUE;
        ds.DepthWriteMask = D3D11_DEPTH_WRITE_MASK_ALL;
        ds.DepthFunc = D3D11_COMPARISON_LESS_EQUAL;
        hr = ID3D11Device_CreateDepthStencilState(g_device, &ds, &g_depth_state);
    }
    if (FAILED(hr)) {
        release_d3d_device();
        return 0;
    }
    return 1;
}

static int ensure_window_class(void) {
    if (g_atom) return 1;
    WNDCLASSEXW wc;
    memset(&wc, 0, sizeof(wc));
    wc.cbSize = sizeof(wc);
    wc.lpfnWndProc = overlay_wnd_proc;
    wc.hInstance = GetModuleHandleW(NULL);
    wc.hCursor = LoadCursorW(NULL, (LPCWSTR)(ULONG_PTR)32512);
    wc.lpszClassName = D3D_CLASS_NAME;
    g_atom = RegisterClassExW(&wc);
    if (!g_atom && GetLastError() == ERROR_CLASS_ALREADY_EXISTS) g_atom = 1;
    return g_atom != 0;
}

static int create_overlay_swap(int w, int h) {
    if (!ensure_window_class()) return 0;

    if (!g_dcomp_mod) g_dcomp_mod = LoadLibraryW(L"dcomp.dll");
    if (g_dcomp_mod && !p_dcomp_create) {
        p_dcomp_create = (DCompCreateDeviceFn)(void *)GetProcAddress(g_dcomp_mod, "DCompositionCreateDevice");
    }

    IDXGIDevice *dxgi_dev = NULL;
    IDXGIAdapter *adapter = NULL;
    IDXGIFactory2 *fac2 = NULL;
    IDXGIFactory *fac1 = NULL;
    HRESULT hr = ID3D11Device_QueryInterface(g_device, &IID_IDXGIDevice, (void **)&dxgi_dev);
    if (SUCCEEDED(hr)) hr = IDXGIDevice_GetAdapter(dxgi_dev, &adapter);
    if (FAILED(hr) || !dxgi_dev || !adapter) {
        RELEASE_COM(adapter);
        RELEASE_COM(dxgi_dev);
        return 0;
    }

    int dcomp_ok = 0;
    if (p_dcomp_create && SUCCEEDED(IDXGIAdapter_GetParent(adapter, &IID_TrsIDXGIFactory2, (void **)&fac2)) && fac2) {
        DWORD ex = WS_EX_NOREDIRECTIONBITMAP | WS_EX_LAYERED | WS_EX_TRANSPARENT |
                WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE | WS_EX_TOPMOST;
        if (!g_overlay) {
            g_overlay = CreateWindowExW(ex, D3D_CLASS_NAME, L"Transcen D3D11 Overlay",
                    WS_POPUP, 0, 0, w, h, NULL, NULL, GetModuleHandleW(NULL), NULL);
        }
        if (g_overlay) {
            DXGI_SWAP_CHAIN_DESC1 sd;
            memset(&sd, 0, sizeof(sd));
            sd.Width = (UINT)w;
            sd.Height = (UINT)h;
            sd.Format = DXGI_FORMAT_B8G8R8A8_UNORM;
            sd.SampleDesc.Count = 1;
            sd.BufferUsage = DXGI_USAGE_RENDER_TARGET_OUTPUT;
            sd.BufferCount = 2;
            sd.SwapEffect = DXGI_SWAP_EFFECT_FLIP_SEQUENTIAL;
            sd.AlphaMode = DXGI_ALPHA_MODE_PREMULTIPLIED;
            hr = IDXGIFactory2_CreateSwapChainForComposition(fac2, (IUnknown *)g_device, &sd, NULL, &g_swap1);
            if (SUCCEEDED(hr) && g_swap1) {
                hr = p_dcomp_create(dxgi_dev, &IID_TrsIDCompositionDevice, &g_dcomp_dev);
                if (SUCCEEDED(hr) && g_dcomp_dev) {
                    hr = ((HRESULT (STDMETHODCALLTYPE *)(void *, HWND, BOOL, void **))com_slot(g_dcomp_dev, 6))(
                            g_dcomp_dev, g_overlay, TRUE, &g_dcomp_target);
                }
                if (SUCCEEDED(hr) && g_dcomp_target) {
                    hr = ((HRESULT (STDMETHODCALLTYPE *)(void *, void **))com_slot(g_dcomp_dev, 7))(
                            g_dcomp_dev, &g_dcomp_visual);
                }
                if (SUCCEEDED(hr) && g_dcomp_visual) {
                    hr = ((HRESULT (STDMETHODCALLTYPE *)(void *, IUnknown *))com_slot(g_dcomp_visual, 15))(
                            g_dcomp_visual, (IUnknown *)g_swap1);
                }
                if (SUCCEEDED(hr)) {
                    hr = ((HRESULT (STDMETHODCALLTYPE *)(void *, void *))com_slot(g_dcomp_target, 3))(
                            g_dcomp_target, g_dcomp_visual);
                }
                if (SUCCEEDED(hr)) {
                    hr = ((HRESULT (STDMETHODCALLTYPE *)(void *))com_slot(g_dcomp_dev, 3))(g_dcomp_dev);
                }
                if (SUCCEEDED(hr)) {
                    dcomp_ok = 1;
                    g_use_dcomp = 1;
                }
            }
        }
        RELEASE_COM(fac2);
    }

    if (!dcomp_ok) {
        release_swap_resources();
        if (g_overlay && IsWindow(g_overlay)) {
            DestroyWindow(g_overlay);
            g_overlay = NULL;
        }
        g_use_dcomp = 0;
        if (SUCCEEDED(IDXGIAdapter_GetParent(adapter, &IID_IDXGIFactory, (void **)&fac1)) && fac1) {
            DWORD ex = WS_EX_LAYERED | WS_EX_TRANSPARENT | WS_EX_TOOLWINDOW |
                    WS_EX_NOACTIVATE | WS_EX_TOPMOST;
            g_overlay = CreateWindowExW(ex, D3D_CLASS_NAME, L"Transcen D3D11 Overlay",
                    WS_POPUP, 0, 0, w, h, NULL, NULL, GetModuleHandleW(NULL), NULL);
            if (g_overlay) {
                SetLayeredWindowAttributes(g_overlay, RGB(1, 2, 3), 255, LWA_COLORKEY);
                DXGI_SWAP_CHAIN_DESC desc;
                memset(&desc, 0, sizeof(desc));
                desc.BufferDesc.Width = (UINT)w;
                desc.BufferDesc.Height = (UINT)h;
                desc.BufferDesc.RefreshRate.Denominator = 1;
                desc.BufferDesc.Format = DXGI_FORMAT_B8G8R8A8_UNORM;
                desc.SampleDesc.Count = 1;
                desc.BufferUsage = DXGI_USAGE_RENDER_TARGET_OUTPUT;
                desc.BufferCount = 2;
                desc.OutputWindow = g_overlay;
                desc.Windowed = TRUE;
                desc.SwapEffect = DXGI_SWAP_EFFECT_DISCARD;
                hr = IDXGIFactory_CreateSwapChain(fac1, (IUnknown *)g_device, &desc, &g_swap);
            }
            RELEASE_COM(fac1);
        }
    }

    RELEASE_COM(adapter);
    RELEASE_COM(dxgi_dev);

    ID3D11Texture2D *back = NULL;
    if (g_use_dcomp && g_swap1) {
        hr = IDXGISwapChain1_GetBuffer(g_swap1, 0, &IID_ID3D11Texture2D, (void **)&back);
    } else if (!g_use_dcomp && g_swap) {
        hr = IDXGISwapChain_GetBuffer(g_swap, 0, &IID_ID3D11Texture2D, (void **)&back);
    } else {
        hr = E_FAIL;
    }
    if (SUCCEEDED(hr) && back) {
        hr = ID3D11Device_CreateRenderTargetView(g_device, (ID3D11Resource *)back, NULL, &g_rtv);
    }
    RELEASE_COM(back);
    if (FAILED(hr) || !g_rtv) {
        destroy_overlay_window();
        return 0;
    }

    D3D11_TEXTURE2D_DESC dd;
    memset(&dd, 0, sizeof(dd));
    dd.Width = (UINT)w;
    dd.Height = (UINT)h;
    dd.MipLevels = 1;
    dd.ArraySize = 1;
    dd.Format = DXGI_FORMAT_D24_UNORM_S8_UINT;
    dd.SampleDesc.Count = 1;
    dd.Usage = D3D11_USAGE_DEFAULT;
    dd.BindFlags = D3D11_BIND_DEPTH_STENCIL;
    hr = ID3D11Device_CreateTexture2D(g_device, &dd, NULL, &g_depth_tex);
    if (SUCCEEDED(hr) && g_depth_tex) {
        hr = ID3D11Device_CreateDepthStencilView(g_device, (ID3D11Resource *)g_depth_tex, NULL, &g_dsv);
    }
    if (FAILED(hr) || !g_dsv) {
        destroy_overlay_window();
        return 0;
    }

    g_swap_w = w;
    g_swap_h = h;
    return 1;
}

static int ensure_swap_size(int w, int h) {
    if (g_overlay && IsWindow(g_overlay) && (g_swap1 || g_swap) && g_rtv && g_dsv) {
        if (g_swap_w == w && g_swap_h == h) return 1;
        release_swap_resources();
    }
    return create_overlay_swap(w, h);
}

static int upload_skin(JNIEnv *env, jintArray skin, jint tw, jint th, jint rev) {
    if (g_skin_tex && g_skin_srv && g_skin_revision == rev && g_skin_w == tw && g_skin_h == th) {
        return 1;
    }
    if (!skin || tw <= 0 || th <= 0) return g_skin_srv != NULL;
    jsize len = (*env)->GetArrayLength(env, skin);
    if (len < tw * th) return 0;
    jint *argb = (*env)->GetIntArrayElements(env, skin, NULL);
    if (!argb) return 0;

    RELEASE_COM(g_skin_srv);
    RELEASE_COM(g_skin_tex);

    D3D11_TEXTURE2D_DESC td;
    memset(&td, 0, sizeof(td));
    td.Width = (UINT)tw;
    td.Height = (UINT)th;
    td.MipLevels = 1;
    td.ArraySize = 1;
    td.Format = DXGI_FORMAT_B8G8R8A8_UNORM;
    td.SampleDesc.Count = 1;
    td.Usage = D3D11_USAGE_IMMUTABLE;
    td.BindFlags = D3D11_BIND_SHADER_RESOURCE;
    D3D11_SUBRESOURCE_DATA init;
    memset(&init, 0, sizeof(init));
    init.pSysMem = argb;
    init.SysMemPitch = (UINT)(tw * 4);
    HRESULT hr = ID3D11Device_CreateTexture2D(g_device, &td, &init, &g_skin_tex);
    (*env)->ReleaseIntArrayElements(env, skin, argb, JNI_ABORT);
    if (FAILED(hr) || !g_skin_tex) return 0;

    hr = ID3D11Device_CreateShaderResourceView(g_device, (ID3D11Resource *)g_skin_tex, NULL, &g_skin_srv);
    if (FAILED(hr) || !g_skin_srv) {
        RELEASE_COM(g_skin_tex);
        return 0;
    }
    g_skin_revision = rev;
    g_skin_w = tw;
    g_skin_h = th;
    return 1;
}

static jint JNICALL native_present(JNIEnv *env, jclass self, jlong owner_window,
        jint width, jint height, jfloatArray verts, jint count,
        jintArray skin, jint skin_w, jint skin_h, jint skin_rev) {
    (void)self;
    ensure_lock();
    EnterCriticalSection(&g_lock);

    HWND owner = (HWND)(intptr_t)owner_window;
    g_owner = owner;
    POINT pos;
    SIZE sz;
    if (!query_owner_client(owner, &pos, &sz) || width <= 0 || height <= 0 || count <= 0 || !verts) {
        hide_window_internal();
        LeaveCriticalSection(&g_lock);
        return 0;
    }
    if (!ensure_device() || !ensure_swap_size(sz.cx, sz.cy) ||
            !upload_skin(env, skin, skin_w, skin_h, skin_rev)) {
        hide_window_internal();
        LeaveCriticalSection(&g_lock);
        return -1;
    }

    jsize arr_len = (*env)->GetArrayLength(env, verts);
    int vcount = count;
    if (vcount > arr_len / 6) vcount = (int)(arr_len / 6);
    if (vcount < 3) {
        hide_window_internal();
        LeaveCriticalSection(&g_lock);
        return 0;
    }
    if (vcount > g_vertex_capacity) {
        RELEASE_COM(g_vertex_buffer);
        D3D11_BUFFER_DESC bd;
        memset(&bd, 0, sizeof(bd));
        bd.ByteWidth = (UINT)(vcount * 6 * (int)sizeof(float));
        bd.Usage = D3D11_USAGE_DYNAMIC;
        bd.BindFlags = D3D11_BIND_VERTEX_BUFFER;
        bd.CPUAccessFlags = D3D11_CPU_ACCESS_WRITE;
        if (FAILED(ID3D11Device_CreateBuffer(g_device, &bd, NULL, &g_vertex_buffer)) || !g_vertex_buffer) {
            hide_window_internal();
            LeaveCriticalSection(&g_lock);
            return -2;
        }
        g_vertex_capacity = vcount;
    }

    D3D11_MAPPED_SUBRESOURCE map;
    if (FAILED(ID3D11DeviceContext_Map(g_context, (ID3D11Resource *)g_vertex_buffer,
            0, D3D11_MAP_WRITE_DISCARD, 0, &map))) {
        hide_window_internal();
        LeaveCriticalSection(&g_lock);
        return -3;
    }
    jfloat *src = (*env)->GetFloatArrayElements(env, verts, NULL);
    if (!src) {
        ID3D11DeviceContext_Unmap(g_context, (ID3D11Resource *)g_vertex_buffer, 0);
        hide_window_internal();
        LeaveCriticalSection(&g_lock);
        return -4;
    }
    float *dst = (float *)map.pData;
    float fw = (float)width;
    float fh = (float)height;
    for (int i = 0; i < vcount; i++) {
        float sx = src[i * 6 + 0];
        float sy = src[i * 6 + 1];
        float ndc_z = src[i * 6 + 2];
        float invw = src[i * 6 + 3];
        if (invw <= 1e-7f) invw = 1e-7f;
        float clip_w = 1.0f / invw;
        float ndc_x = (sx / fw) * 2.0f - 1.0f;
        float ndc_y = 1.0f - (sy / fh) * 2.0f;
        float d3d_z = ndc_z * 0.5f + 0.5f;
        if (d3d_z < 0.0f) d3d_z = 0.0f;
        if (d3d_z > 1.0f) d3d_z = 1.0f;
        dst[i * 6 + 0] = ndc_x * clip_w;
        dst[i * 6 + 1] = ndc_y * clip_w;
        dst[i * 6 + 2] = d3d_z * clip_w;
        dst[i * 6 + 3] = clip_w;
        dst[i * 6 + 4] = src[i * 6 + 4];
        dst[i * 6 + 5] = src[i * 6 + 5];
    }
    (*env)->ReleaseFloatArrayElements(env, verts, src, JNI_ABORT);
    ID3D11DeviceContext_Unmap(g_context, (ID3D11Resource *)g_vertex_buffer, 0);

    SetWindowPos(g_overlay, HWND_TOPMOST, pos.x, pos.y, sz.cx, sz.cy,
            SWP_NOACTIVATE | SWP_NOOWNERZORDER | SWP_SHOWWINDOW);
    SetTimer(g_overlay, WATCHDOG_TIMER_ID, 50, NULL);

    ID3D11DeviceContext_OMSetRenderTargets(g_context, 1, &g_rtv, g_dsv);
    D3D11_VIEWPORT vp = {0.0f, 0.0f, (FLOAT)sz.cx, (FLOAT)sz.cy, 0.0f, 1.0f};
    ID3D11DeviceContext_RSSetViewports(g_context, 1, &vp);
    ID3D11DeviceContext_RSSetState(g_context, g_rasterizer);
    ID3D11DeviceContext_OMSetDepthStencilState(g_context, g_depth_state, 0);
    if (g_use_dcomp) {
        float clear_premul[] = {0.0f, 0.0f, 0.0f, 0.0f};
        ID3D11DeviceContext_ClearRenderTargetView(g_context, g_rtv, clear_premul);
        ID3D11DeviceContext_PSSetShader(g_context, g_ps_dcomp, NULL, 0);
    } else {
        float clear_key[] = {1.0f / 255.0f, 2.0f / 255.0f, 3.0f / 255.0f, 1.0f};
        ID3D11DeviceContext_ClearRenderTargetView(g_context, g_rtv, clear_key);
        ID3D11DeviceContext_PSSetShader(g_context, g_ps_colorkey, NULL, 0);
    }
    ID3D11DeviceContext_ClearDepthStencilView(g_context, g_dsv,
            D3D11_CLEAR_DEPTH | D3D11_CLEAR_STENCIL, 1.0f, 0);
    ID3D11DeviceContext_VSSetShader(g_context, g_vs, NULL, 0);
    ID3D11DeviceContext_PSSetShaderResources(g_context, 0, 1, &g_skin_srv);
    ID3D11DeviceContext_PSSetSamplers(g_context, 0, 1, &g_sampler);
    ID3D11DeviceContext_IASetInputLayout(g_context, g_layout);
    ID3D11DeviceContext_IASetPrimitiveTopology(g_context, D3D11_PRIMITIVE_TOPOLOGY_TRIANGLELIST);
    UINT stride = 6 * sizeof(float);
    UINT offset = 0;
    ID3D11DeviceContext_IASetVertexBuffers(g_context, 0, 1, &g_vertex_buffer, &stride, &offset);
    ID3D11DeviceContext_Draw(g_context, (UINT)vcount, 0);

    HRESULT hr;
    if (g_use_dcomp && g_swap1) {
        hr = IDXGISwapChain1_Present(g_swap1, 0, 0);
        if (SUCCEEDED(hr) && g_dcomp_dev) {
            ((HRESULT (STDMETHODCALLTYPE *)(void *))com_slot(g_dcomp_dev, 3))(g_dcomp_dev);
        }
    } else if (g_swap) {
        hr = IDXGISwapChain_Present(g_swap, 0, 0);
    } else {
        hr = E_FAIL;
    }

    if (hr == DXGI_ERROR_DEVICE_REMOVED || hr == DXGI_ERROR_DEVICE_RESET) {
        release_d3d_device();
        LeaveCriticalSection(&g_lock);
        return -5;
    }
    g_visible = 1;
    g_last_frame_tick = GetTickCount64();
    pump_overlay(g_overlay);

    LeaveCriticalSection(&g_lock);
    return g_use_dcomp ? 2 : 1;
}

static void JNICALL native_hide(JNIEnv *env, jclass self) {
    (void)env;
    (void)self;
    ensure_lock();
    EnterCriticalSection(&g_lock);
    hide_window_internal();
    LeaveCriticalSection(&g_lock);
}

static void JNICALL native_close(JNIEnv *env, jclass self) {
    (void)env;
    (void)self;
    ensure_lock();
    EnterCriticalSection(&g_lock);
    release_d3d_device();
    g_owner = NULL;
    LeaveCriticalSection(&g_lock);
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)reserved;
    JNIEnv *env = NULL;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_8) != JNI_OK || !env) return JNI_ERR;
    jclass cls = (*env)->FindClass(env, "com/example/transcenmod/client/TranscenD3D");
    if (!cls) return JNI_ERR;
    static const JNINativeMethod methods[] = {
        {"present", "(JII[FI[IIII)I", (void *)native_present},
        {"hide", "()V", (void *)native_hide},
        {"close", "()V", (void *)native_close}
    };
    if ((*env)->RegisterNatives(env, cls, methods, (jint)(sizeof(methods) / sizeof(methods[0]))) != JNI_OK) {
        return JNI_ERR;
    }
    return JNI_VERSION_1_8;
}

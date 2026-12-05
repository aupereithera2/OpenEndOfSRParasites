#include <windows.h>
#include <stdint.h>

namespace {
const uint64_t KEY0 = 0x9E3779B97F4A7C15ULL;
const uint64_t KEY1 = 0xC2B2AE3D27D4EB4FULL;

uint64_t seed_for(const char *name) {
    uint64_t hash = KEY1;
    for (const unsigned char *p = (const unsigned char *)name;
         p != NULL && *p != 0; p++) {
        hash ^= *p;
        hash *= 0x100000001B3ULL;
    }
    return hash ^ KEY0;
}
}

extern "C" __declspec(dllexport) int jv_decrypt(
        const char *name, const unsigned char *in,
        unsigned char *out, int length) {
    if (name == NULL || in == NULL || out == NULL || length <= 0) return -1;
    uint64_t state = seed_for(name);
    for (int i = 0; i < length; i++) {
        state ^= state << 13;
        state ^= state >> 7;
        state ^= state << 17;
        out[i] = (unsigned char)(in[i] ^ (unsigned char)(state ^ (state >> 32)));
    }
    return length;
}

extern "C" __declspec(dllexport) int jv_encrypt(
        const char *name, const unsigned char *in,
        unsigned char *out, int length) {
    return jv_decrypt(name, in, out, length);
}

#ifndef TRANSCEN_SEALED_AUTHORITY_H
#define TRANSCEN_SEALED_AUTHORITY_H
#include <stdint.h>
#include <string.h>
#include <bcrypt.h>

static inline void transcen_authority_decrypt_name(const transcen_authority_entry *image, char *out, size_t cap) {
    if (!image || !out || cap == 0) return;
    size_t n = (size_t)image->name_len;
    if (n >= cap) n = cap - 1;
    uint64_t z = image->name_seed;
    for (size_t i = 0; i < n; i++) {
        z += 0x9E3779B97F4A7C15ULL;
        uint64_t x = z;
        x = (x ^ (x >> 30)) * 0xBF58476D1CE4E5B9ULL;
        x = (x ^ (x >> 27)) * 0x94D049BB133111EBULL;
        x ^= (x >> 31);
        out[i] = (char)(image->enc_name[i] ^ (unsigned char)((x >> ((i & 7) * 8)) & 0xFFU));
    }
    out[n] = '\0';
}

static inline int transcen_authority_match_name(const transcen_authority_entry *image, const char *target) {
    if (!image || !target) return 0;
    size_t tlen = strlen(target);
    if (tlen != (size_t)image->name_len || tlen >= 255) return 0;
    char buf[256];
    transcen_authority_decrypt_name(image, buf, sizeof(buf));
    unsigned int diff = 0;
    for (size_t i = 0; i < tlen; i++) {
        diff |= (unsigned char)buf[i] ^ (unsigned char)target[i];
    }
    SecureZeroMemory(buf, sizeof(buf));
    return diff == 0;
}

static NTSTATUS transcen_unseal_authority(const transcen_authority_entry *image, unsigned char *out) {
    BCRYPT_ALG_HANDLE aes = NULL, sha = NULL;
    BCRYPT_KEY_HANDLE key = NULL;
    BCRYPT_HASH_HANDLE hash = NULL;
    unsigned char material[32] = {0}, digest[32] = {0};
    PUCHAR key_object = NULL;
    ULONG object_size = 0, written = 0, count = 0;
    unsigned char aad[512];
    char dec_name[256];
    size_t name_size = (size_t)image->name_len;
    NTSTATUS status = (NTSTATUS)0xc000000dU;
    BCRYPT_AUTHENTICATED_CIPHER_MODE_INFO auth;

    if (name_size == 0 || name_size >= sizeof(dec_name) || name_size > sizeof(aad) - 33 || image->size < 4 || !out) {
        return status;
    }
    transcen_authority_decrypt_name(image, dec_name, sizeof(dec_name));
    memcpy(aad, dec_name, name_size);
    memcpy(aad + name_size, image->sha256, 32);
    aad[name_size + 32] = image->format;
    SecureZeroMemory(dec_name, sizeof(dec_name));

    for (size_t i = 0; i < 32; i++) {
        unsigned int m0 = (unsigned int)(transcen_k0[i] ^ transcen_k1[i]);
        unsigned int m1 = (unsigned int)((transcen_k2[i] & ~transcen_k3[i]) | (~transcen_k2[i] & transcen_k3[i]));
        unsigned int sum = ((m0 ^ m1) + ((m0 & m1) << 1)) & 0xFFU;
        material[i] = (unsigned char)sum;
    }

    status = BCryptOpenAlgorithmProvider(&aes, BCRYPT_AES_ALGORITHM, NULL, 0);
    if (status < 0) goto cleanup;
    status = BCryptSetProperty(aes, BCRYPT_CHAINING_MODE, (PUCHAR)BCRYPT_CHAIN_MODE_GCM, sizeof(BCRYPT_CHAIN_MODE_GCM), 0);
    if (status < 0) goto cleanup;
    status = BCryptGetProperty(aes, BCRYPT_OBJECT_LENGTH, (PUCHAR)&object_size, sizeof(object_size), &written, 0);
    if (status < 0) goto cleanup;
    key_object = (PUCHAR)HeapAlloc(GetProcessHeap(), HEAP_ZERO_MEMORY, object_size);
    if (!key_object) { status = (NTSTATUS)0xc0000017U; goto cleanup; }
    status = BCryptGenerateSymmetricKey(aes, &key, key_object, object_size, material, 32, 0);
    if (status < 0) goto cleanup;
    BCRYPT_INIT_AUTH_MODE_INFO(auth);
    auth.pbNonce = (PUCHAR)image->nonce;
    auth.cbNonce = 12;
    auth.pbTag = (PUCHAR)image->tag;
    auth.cbTag = 16;
    auth.pbAuthData = aad;
    auth.cbAuthData = (ULONG)name_size + 33;
    status = BCryptDecrypt(key, (PUCHAR)image->cipher, (ULONG)image->size, &auth, NULL, 0, out, (ULONG)image->size, &count, 0);
    if (status < 0) goto cleanup;
    if (count != (ULONG)image->size) { status = (NTSTATUS)0xc000a002U; goto cleanup; }
    status = BCryptOpenAlgorithmProvider(&sha, BCRYPT_SHA256_ALGORITHM, NULL, 0);
    if (status < 0) goto cleanup;
    status = BCryptCreateHash(sha, &hash, NULL, 0, NULL, 0, 0);
    if (status < 0) goto cleanup;
    status = BCryptHashData(hash, out, (ULONG)image->size, 0);
    if (status < 0) goto cleanup;
    status = BCryptFinishHash(hash, digest, 32, 0);
    if (status < 0) goto cleanup;
    unsigned int different = 0;
    for (size_t i = 0; i < 32; i++) different |= digest[i] ^ image->sha256[i];
    if (different) status = (NTSTATUS)0xc000a002U;
    if (image->format == 0) {
        if (out[0] != 0xca || out[1] != 0xfe || out[2] != 0xba || out[3] != 0xbe) status = (NTSTATUS)0xc000a002U;
    } else if (image->format == 1) {
        if (out[0] != 'P' || out[1] != 'K' || out[2] != 3 || out[3] != 4) status = (NTSTATUS)0xc000a002U;
    } else {
        status = (NTSTATUS)0xc000a002U;
    }
cleanup:
    if (hash) BCryptDestroyHash(hash);
    if (sha) BCryptCloseAlgorithmProvider(sha, 0);
    if (key) BCryptDestroyKey(key);
    if (aes) BCryptCloseAlgorithmProvider(aes, 0);
    if (key_object) { SecureZeroMemory(key_object, object_size); HeapFree(GetProcessHeap(), 0, key_object); }
    SecureZeroMemory(material, sizeof(material));
    SecureZeroMemory(digest, sizeof(digest));
    SecureZeroMemory(aad, sizeof(aad));
    if (status < 0) SecureZeroMemory(out, (size_t)image->size);
    return status;
}
#endif

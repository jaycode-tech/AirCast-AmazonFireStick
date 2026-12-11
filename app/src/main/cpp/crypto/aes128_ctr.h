#ifndef AIRCAST_AES128_CTR_H
#define AIRCAST_AES128_CTR_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct {
    uint8_t round_keys[176];
    uint8_t counter[16];
    uint8_t keystream[16];
    size_t offset_in_block;
} aes128_ctr_ctx;

void aes128_ctr_init(aes128_ctr_ctx* ctx, const uint8_t key[16], const uint8_t iv[16]);
void aes128_ctr_stream_xor(aes128_ctr_ctx* ctx, const uint8_t* input, uint8_t* output, size_t length);

void aes128_ctr_xor(
    const uint8_t key[16],
    const uint8_t iv[16],
    const uint8_t* input,
    uint8_t* output,
    size_t length
);

void aes128_cbc_decrypt(
    const uint8_t key[16],
    const uint8_t iv[16],
    const uint8_t* input,
    uint8_t* output,
    size_t length
);

#ifdef __cplusplus
}
#endif

#endif // AIRCAST_AES128_CTR_H

#ifndef BILL_PROTOCOL_H
#define BILL_PROTOCOL_H

#include <stddef.h>
#include <stdint.h>

#define BILL_PAYLOAD_MAX 4096U
#define BILL_FRAME_MAX (BILL_PAYLOAD_MAX + 12U)
#define BILL_FRAME_TIMEOUT_MS 500U
#define BILL_STALE_MS 6000U
#define BILL_LINES_MAX 10U
#define BILL_LINE_COLUMNS 28U
#define BILL_IDENTIFY_NONCE_LENGTH 32U
#define BILL_IDENTIFY_RESPONSE_LENGTH 83U

typedef struct {
    uint32_t glyph[40];
    uint8_t length;
} BillText;

typedef struct {
    BillText title, status, total;
    BillText lines[BILL_LINES_MAX];
    uint16_t page, pages;
    uint8_t line_count;
} BillScreen;

/* Called synchronously with a validated frame. reason=0: render SCREEN then ACK;
 * 1/2: send NACK. screen is valid only during this callback. */
typedef void (*BillFrameHandler)(void *context, uint32_t sequence,
                                 uint8_t reason, const BillScreen *screen);

/* Optional read-only discovery callback; nonce is exactly 32 bytes, not a C string.
 * Like frame handling, this runs only from the caller's main-loop feed. */
typedef void (*BillIdentifyHandler)(void *context, const char *nonce);

typedef struct {
    uint8_t bytes[BILL_FRAME_MAX];
    size_t used;
    uint32_t last_byte_ms;
    BillScreen screen;
    BillFrameHandler handler;
    void *context;
    BillIdentifyHandler identify_handler;
    char identify_nonce[BILL_IDENTIFY_NONCE_LENGTH];
    uint8_t identify_used, identify_discard;
    uint32_t crc_errors, length_errors, timeouts, valid_frames, schema_errors;
} BillDecoder;

uint16_t bill_crc16(const uint8_t *bytes, size_t length);
int bill_parse_screen(const uint8_t *json, size_t length, BillScreen *out);
void bill_decoder_init(BillDecoder *decoder, BillFrameHandler handler, void *context);
void bill_decoder_reset(BillDecoder *decoder);
void bill_decoder_tick(BillDecoder *decoder, uint32_t now_ms);
void bill_decoder_feed(BillDecoder *decoder, uint8_t byte, uint32_t now_ms);
/* reason=0 creates ACK; reason=1/2 creates NACK. Output capacity must be 13. */
size_t bill_response(uint8_t out[13], uint32_t sequence, uint8_t reason);
/* UID words are formatted word0, word1, word2, each as eight uppercase hex digits.
 * Output is exactly BILL_IDENTIFY_RESPONSE_LENGTH bytes, including LF, no NUL. */
size_t bill_identify_response(uint8_t out[BILL_IDENTIFY_RESPONSE_LENGTH],
                              const char nonce[BILL_IDENTIFY_NONCE_LENGTH],
                              const uint32_t uid[3]);

#endif

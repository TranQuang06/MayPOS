#ifndef BILL_PROTOCOL_H
#define BILL_PROTOCOL_H

#include <stddef.h>
#include <stdint.h>

#define BILL_PAYLOAD_MAX 4096U
#define BILL_FRAME_MAX (BILL_PAYLOAD_MAX + 12U)
#define BILL_FRAME_TIMEOUT_MS 500U
#define BILL_STALE_MS 6000U
#define BILL_LINES_MAX 10U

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

typedef struct {
    uint8_t bytes[BILL_FRAME_MAX];
    size_t used;
    uint32_t last_byte_ms;
    BillScreen screen;
    BillFrameHandler handler;
    void *context;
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

#endif

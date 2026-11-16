#include "bill_protocol.h"
#include <string.h>

typedef struct { const uint8_t *p, *end; } Json;

static void space(Json *j)
{
    while (j->p < j->end && (*j->p == ' ' || *j->p == '\t' ||
           *j->p == '\r' || *j->p == '\n')) ++j->p;
}

static int take(Json *j, uint8_t c)
{
    space(j);
    if (j->p == j->end || *j->p != c) return 0;
    ++j->p;
    return 1;
}

static int hex4(Json *j, uint32_t *value)
{
    uint32_t n = 0;
    for (unsigned i = 0; i < 4; ++i) {
        if (j->p == j->end) return 0;
        uint8_t c = *j->p++;
        unsigned digit;
        if (c >= '0' && c <= '9') digit = c - '0';
        else if (c >= 'a' && c <= 'f') digit = c - 'a' + 10U;
        else if (c >= 'A' && c <= 'F') digit = c - 'A' + 10U;
        else return 0;
        n = (n << 4) | digit;
    }
    *value = n;
    return 1;
}

static int codepoint(Json *j, uint32_t *out)
{
    if (j->p == j->end) return 0;
    uint32_t c = *j->p++;
    if (c == '\\') {
        if (j->p == j->end) return 0;
        c = *j->p++;
        switch (c) {
        case '"': case '\\': case '/': break;
        case 'b': c = 8; break;
        case 'f': c = 12; break;
        case 'n': c = 10; break;
        case 'r': c = 13; break;
        case 't': c = 9; break;
        case 'u':
            if (!hex4(j, &c)) return 0;
            if (c >= 0xD800U && c <= 0xDBFFU) {
                uint32_t low;
                if ((size_t)(j->end - j->p) < 2 || j->p[0] != '\\' || j->p[1] != 'u') return 0;
                j->p += 2;
                if (!hex4(j, &low) || low < 0xDC00U || low > 0xDFFFU) return 0;
                c = 0x10000U + ((c - 0xD800U) << 10) + low - 0xDC00U;
            } else if (c >= 0xDC00U && c <= 0xDFFFU) return 0;
            break;
        default: return 0;
        }
    } else if (c >= 0x80U) {
        unsigned count;
        uint32_t minimum;
        if (c >= 0xC2U && c <= 0xDFU) { count = 1; minimum = 0x80U; c &= 0x1FU; }
        else if (c >= 0xE0U && c <= 0xEFU) { count = 2; minimum = 0x800U; c &= 0x0FU; }
        else if (c >= 0xF0U && c <= 0xF4U) { count = 3; minimum = 0x10000U; c &= 7U; }
        else return 0;
        for (unsigned i = 0; i < count; ++i) {
            if (j->p == j->end || (*j->p & 0xC0U) != 0x80U) return 0;
            c = (c << 6) | (*j->p++ & 0x3FU);
        }
        if (c < minimum || c > 0x10FFFFU || (c >= 0xD800U && c <= 0xDFFFU)) return 0;
    }
    if (c < 0x20U || (c >= 0x7FU && c <= 0x9FU)) return 0;
    *out = c;
    return 1;
}

static int text(Json *j, BillText *out, unsigned max)
{
    if (!take(j, '"')) return 0;
    out->length = 0;
    while (j->p < j->end && *j->p != '"') {
        if (out->length == max || !codepoint(j, &out->glyph[out->length])) return 0;
        ++out->length;
    }
    if (j->p == j->end) return 0;
    ++j->p;
    return 1;
}

static int integer(Json *j, uint16_t *out)
{
    uint32_t n = 0;
    space(j);
    if (j->p == j->end || *j->p < '1' || *j->p > '9') return 0;
    do {
        n = n * 10U + *j->p++ - '0';
        if (n > 65535U) return 0;
    } while (j->p < j->end && *j->p >= '0' && *j->p <= '9');
    *out = (uint16_t)n;
    return 1;
}

static int key_equal(const BillText *key, const char *name)
{
    size_t length = strlen(name);
    if (key->length != length) return 0;
    for (size_t i = 0; i < length; ++i) if (key->glyph[i] != (uint8_t)name[i]) return 0;
    return 1;
}

int bill_parse_screen(const uint8_t *json, size_t length, BillScreen *out)
{
    static const char *const names[] = { "title", "status", "total", "page", "pages", "lines" };
    Json j = { json, json + length };
    unsigned seen = 0;
    memset(out, 0, sizeof(*out));
    if (!take(&j, '{')) return 0;
    for (;;) {
        BillText key;
        unsigned field;
        if (!text(&j, &key, 6) || !take(&j, ':')) return 0;
        for (field = 0; field < 6; ++field) if (key_equal(&key, names[field])) break;
        if (field == 6 || (seen & (1U << field))) return 0;
        seen |= 1U << field;
        switch (field) {
        case 0: if (!text(&j, &out->title, 40)) return 0; break;
        case 1: if (!text(&j, &out->status, 40)) return 0; break;
        case 2: if (!text(&j, &out->total, 40)) return 0; break;
        case 3: if (!integer(&j, &out->page)) return 0; break;
        case 4: if (!integer(&j, &out->pages)) return 0; break;
        case 5:
            if (!take(&j, '[')) return 0;
            space(&j);
            if (j.p < j.end && *j.p == ']') { ++j.p; break; }
            for (;;) {
                if (out->line_count == BILL_LINES_MAX ||
                    !text(&j, &out->lines[out->line_count], BILL_LINE_COLUMNS)) return 0;
                ++out->line_count;
                if (take(&j, ']')) break;
                if (!take(&j, ',')) return 0;
            }
            break;
        default: return 0;
        }
        if (take(&j, '}')) break;
        if (!take(&j, ',')) return 0;
    }
    space(&j);
    return j.p == j.end && seen == 0x3FU && out->page <= out->pages;
}

uint16_t bill_crc16(const uint8_t *bytes, size_t length)
{
    uint16_t crc = 0xFFFFU;
    for (size_t i = 0; i < length; ++i) {
        crc ^= (uint16_t)((uint16_t)bytes[i] << 8);
        for (unsigned bit = 0; bit < 8; ++bit)
            crc = (uint16_t)((crc & 0x8000U) ? ((uint32_t)crc << 1) ^ 0x1021U : (uint32_t)crc << 1);
    }
    return crc;
}

static uint16_t le16(const uint8_t *p) { return (uint16_t)(p[0] | (uint16_t)p[1] << 8); }
static uint32_t le32(const uint8_t *p)
{
    return (uint32_t)p[0] | (uint32_t)p[1] << 8 | (uint32_t)p[2] << 16 | (uint32_t)p[3] << 24;
}

void bill_decoder_reset(BillDecoder *d)
{
    d->used = 0;
    d->identify_used = 0;
    d->identify_discard = 0;
}
void bill_decoder_init(BillDecoder *d, BillFrameHandler handler, void *context)
{
    memset(d, 0, sizeof(*d));
    d->handler = handler;
    d->context = context;
}
static void discard(BillDecoder *d, size_t n);
static void decode_pending(BillDecoder *d);

void bill_decoder_tick(BillDecoder *d, uint32_t now_ms)
{
    if ((uint32_t)(now_ms - d->last_byte_ms) >= BILL_FRAME_TIMEOUT_MS) {
        d->identify_used = 0;
        d->identify_discard = 0;
    }
    if (d->used && (uint32_t)(now_ms - d->last_byte_ms) >= BILL_FRAME_TIMEOUT_MS) {
        ++d->timeouts;
        /* A corrupted in-range length can enclose a later complete frame.
         * Expire the incomplete candidate, not every later sync in the buffer. */
        while (d->used) {
            discard(d, 1);
            decode_pending(d);
        }
    }
}

static void discard(BillDecoder *d, size_t n)
{
    d->used -= n;
    if (d->used) memmove(d->bytes, d->bytes + n, d->used);
}

static void decode_pending(BillDecoder *d)
{
    for (;;) {
        if (!d->used) return;
        if (d->bytes[0] != 0xA5U) { discard(d, 1); continue; }
        if (d->used < 2) return;
        if (d->bytes[1] != 0x5AU) { discard(d, 1); continue; }
        if (d->used < 10) return;
        size_t length = le16(d->bytes + 8);
        if (length > BILL_PAYLOAD_MAX) { ++d->length_errors; discard(d, 1); continue; }
        size_t frame_length = length + 12;
        if (d->used < frame_length) return;
        if (bill_crc16(d->bytes + 2, length + 8) != le16(d->bytes + length + 10)) {
            ++d->crc_errors;
            discard(d, 1);
            continue;
        }
        uint32_t sequence = le32(d->bytes + 4);
        uint8_t reason = 0;
        if (d->bytes[2] != 1 || d->bytes[3] != 1) reason = 1;
        else if (!bill_parse_screen(d->bytes + 10, length, &d->screen)) {
            reason = 2;
            ++d->schema_errors;
        } else ++d->valid_frames;
        if (d->handler) d->handler(d->context, sequence, reason, reason ? NULL : &d->screen);
        discard(d, frame_length);
    }
}

static void identify_feed(BillDecoder *d, uint8_t byte)
{
    static const char prefix[] = "POS_IDENTIFY ";
    const unsigned prefix_length = sizeof(prefix) - 1U;
    if (byte == '\n') {
        uint8_t complete = !d->identify_discard &&
            d->identify_used == prefix_length + BILL_IDENTIFY_NONCE_LENGTH;
        d->identify_used = 0;
        d->identify_discard = 0;
        if (complete) d->identify_handler(d->context, d->identify_nonce);
        return;
    }
    if (d->identify_discard) return;
    if (d->identify_used < prefix_length) {
        if (byte != (uint8_t)prefix[d->identify_used]) {
            d->identify_discard = 1;
            return;
        }
    } else {
        unsigned index = d->identify_used - prefix_length;
        if (index >= BILL_IDENTIFY_NONCE_LENGTH ||
            !((byte >= '0' && byte <= '9') || (byte >= 'a' && byte <= 'f'))) {
            d->identify_discard = 1;
            return;
        }
        d->identify_nonce[index] = (char)byte;
    }
    ++d->identify_used;
}

void bill_decoder_feed(BillDecoder *d, uint8_t byte, uint32_t now_ms)
{
    bill_decoder_tick(d, now_ms);
    d->last_byte_ms = now_ms;
    /* A binary sync always wins over a partial/malformed ASCII line. Once the
     * decoder owns a frame, none of its header/payload/CRC bytes reach discovery,
     * including bytes later discarded after CRC failure or frame timeout. */
    if (d->identify_handler && !d->used) {
        if (byte != 0xA5U) {
            identify_feed(d, byte);
            return;
        }
        d->identify_used = 0;
        d->identify_discard = 0;
    }
    d->bytes[d->used++] = byte;
    decode_pending(d);
}

size_t bill_response(uint8_t out[13], uint32_t sequence, uint8_t reason)
{
    out[0] = 0xA5; out[1] = 0x5A; out[2] = 1; out[3] = reason ? 0x81 : 0x80;
    for (unsigned i = 0; i < 4; ++i) out[4 + i] = (uint8_t)(sequence >> (8U * i));
    out[8] = reason ? 1 : 0; out[9] = 0;
    if (reason) out[10] = reason;
    size_t end = 10U + out[8];
    uint16_t crc = bill_crc16(out + 2, end - 2);
    out[end] = (uint8_t)crc; out[end + 1] = (uint8_t)(crc >> 8);
    return end + 2;
}

size_t bill_identify_response(uint8_t out[BILL_IDENTIFY_RESPONSE_LENGTH],
                              const char nonce[BILL_IDENTIFY_NONCE_LENGTH],
                              const uint32_t uid[3])
{
    static const char prefix[] = "POS_DEVICE 1 ";
    static const char type[] = " STM32_TFT ";
    static const char hex[] = "0123456789ABCDEF";
    size_t used = sizeof(prefix) - 1U;
    memcpy(out, prefix, used);
    memcpy(out + used, nonce, BILL_IDENTIFY_NONCE_LENGTH);
    used += BILL_IDENTIFY_NONCE_LENGTH;
    memcpy(out + used, type, sizeof(type) - 1U);
    used += sizeof(type) - 1U;
    for (unsigned word = 0; word < 3; ++word)
        for (unsigned digit = 0; digit < 8; ++digit)
            out[used++] = (uint8_t)hex[(uid[word] >> (28U - 4U * digit)) & 15U];
    out[used++] = ' ';
    out[used++] = '1';
    out[used++] = '\n';
    return used;
}

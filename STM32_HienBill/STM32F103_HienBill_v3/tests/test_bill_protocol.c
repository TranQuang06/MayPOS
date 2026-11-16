#include "bill_protocol.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define CHECK(condition) do { \
    if (!(condition)) { \
        fprintf(stderr, "%s:%d: %s\n", __FILE__, __LINE__, #condition); \
        exit(1); \
    } \
} while (0)

static const char nonce[] = "0123456789abcdef0123456789abcdef";
static const char query[] = "POS_IDENTIFY 0123456789abcdef0123456789abcdef\n";
static const uint32_t uid[3] = { 0x00000001U, 0x89ABCDEFU, 0x01234567U };
static const char identity[] =
    "POS_DEVICE 1 0123456789abcdef0123456789abcdef STM32_TFT 0000000189ABCDEF01234567 1\n";
static const char screen[] =
    "{\"title\":\"POS_IDENTIFY 0123456789abcdef\",\"status\":\"READY\","
    "\"total\":\"1 VND\",\"page\":1,\"pages\":1,\"lines\":[\"item\"]}";

typedef struct {
    BillDecoder decoder;
    uint32_t now, sequence;
    unsigned identified, frames;
    uint8_t reason;
    uint8_t response[BILL_IDENTIFY_RESPONSE_LENGTH];
    uint8_t ack[13];
    size_t ack_length;
} Fixture;

static void identified(void *context, const char *received_nonce)
{
    Fixture *f = context;
    CHECK(memcmp(received_nonce, nonce, BILL_IDENTIFY_NONCE_LENGTH) == 0);
    CHECK(bill_identify_response(f->response, received_nonce, uid) == sizeof(identity) - 1U);
    CHECK(memcmp(f->response, identity, sizeof(identity) - 1U) == 0);
    ++f->identified;
}

static void framed(void *context, uint32_t sequence, uint8_t reason, const BillScreen *value)
{
    Fixture *f = context;
    CHECK((reason == 0) == (value != NULL));
    if (value) {
        CHECK(value->page == 1 && value->pages == 1 && value->line_count == 1);
        CHECK(value->title.length != 0 && value->title.glyph[0] == 'P');
    }
    f->sequence = sequence;
    f->reason = reason;
    f->ack_length = bill_response(f->ack, sequence, reason);
    CHECK(f->ack_length == (reason ? 13U : 12U));
    CHECK(f->ack[0] == 0xA5 && f->ack[1] == 0x5A && f->ack[2] == 1);
    CHECK(f->ack[3] == (reason ? 0x81 : 0x80));
    if (reason) CHECK(f->ack[10] == reason);
    ++f->frames;
}

static void init(Fixture *f)
{
    memset(f, 0, sizeof(*f));
    bill_decoder_init(&f->decoder, framed, f);
    f->decoder.identify_handler = identified;
}

static void feed(Fixture *f, const void *data, size_t length)
{
    const uint8_t *bytes = data;
    for (size_t i = 0; i < length; ++i)
        bill_decoder_feed(&f->decoder, bytes[i], ++f->now);
}

static void text(Fixture *f, const char *value)
{
    feed(f, value, strlen(value));
}

static size_t frame_bytes(uint8_t out[BILL_FRAME_MAX], const void *payload,
                          size_t length, uint8_t version, uint32_t sequence)
{
    CHECK(length <= BILL_PAYLOAD_MAX);
    out[0] = 0xA5; out[1] = 0x5A; out[2] = version; out[3] = 1;
    for (unsigned i = 0; i < 4; ++i) out[4 + i] = (uint8_t)(sequence >> (8U * i));
    out[8] = (uint8_t)length; out[9] = (uint8_t)(length >> 8);
    memcpy(out + 10, payload, length);
    uint16_t crc = bill_crc16(out + 2, length + 8);
    out[length + 10] = (uint8_t)crc;
    out[length + 11] = (uint8_t)(crc >> 8);
    return length + 12;
}

static void valid_screen(Fixture *f)
{
    uint8_t bytes[BILL_FRAME_MAX];
    size_t length = frame_bytes(bytes, screen, sizeof(screen) - 1U, 1, 0x12345678U);
    unsigned previous = f->frames;
    feed(f, bytes, length);
    CHECK(f->frames == previous + 1U && f->reason == 0 && f->sequence == 0x12345678U);
    CHECK(f->decoder.used == 0);
}

static void test_fragmented_identity(void)
{
    Fixture f;
    init(&f);
    text(&f, "\n\n");
    for (size_t i = 0; i < sizeof(query) - 2U; ++i) {
        feed(&f, query + i, 1);
        CHECK(f.identified == 0 && f.frames == 0);
        f.now += 7;
    }
    text(&f, "\n");
    CHECK(f.identified == 1 && f.frames == 0);
    CHECK(f.decoder.valid_frames == 0 && f.decoder.schema_errors == 0);
    text(&f, query);
    CHECK(f.identified == 2);
    valid_screen(&f);
    CHECK(f.identified == 2);
    text(&f, query);
    CHECK(f.identified == 3);
}

static void test_malformed_lines(void)
{
    static const char *const bad[] = {
        "POS_IDENTIFY\n", "POS_IDENTIFY \n",
        "POS_IDENTIFY 0123456789abcdef0123456789abcde\n",
        "POS_IDENTIFY 0123456789abcdef0123456789abcdef0\n",
        "POS_IDENTIFY 0123456789abcdef0123456789abcdeF\n",
        "POS_IDENTIFY 0123456789abcdef0123456789abcdeg\n",
        "POS_IDENTIFY 0123456789abcdef0123456789abcdef\r\n",
        "POS_IDENTIFY 0123456789abcdef0123456789abcdef \n",
        "POS_IDENTIFY  0123456789abcdef0123456789abcdef\n",
        " POS_IDENTIFY 0123456789abcdef0123456789abcdef\n",
        "noisePOS_IDENTIFY 0123456789abcdef0123456789abcdef\n"
    };
    Fixture f;
    init(&f);
    for (size_t i = 0; i < sizeof(bad) / sizeof(bad[0]); ++i) {
        text(&f, bad[i]);
        CHECK(f.identified == i);
        text(&f, query);
        CHECK(f.identified == i + 1U);
    }
    unsigned previous = f.identified;
    char nul_query[sizeof(query) - 1U];
    memcpy(nul_query, query, sizeof(nul_query));
    nul_query[20] = '\0';
    feed(&f, nul_query, sizeof(nul_query));
    CHECK(f.identified == previous);
    text(&f, query);
    CHECK(f.identified == previous + 1U);
    previous = f.identified;
    for (unsigned i = 0; i < 10000; ++i) text(&f, "P");
    text(&f, query); /* No LF before the query: still the same invalid line. */
    CHECK(f.identified == previous);
    text(&f, query);
    CHECK(f.identified == previous + 1U);
    valid_screen(&f);
}

static void test_binary_isolation(void)
{
    Fixture f;
    uint8_t bytes[BILL_FRAME_MAX];
    init(&f);
    /* A CRC-valid SCREEN envelope can contain a complete raw query, but such
     * payload is not valid SCREEN JSON: it must NACK schema, never identify. */
    size_t length = frame_bytes(bytes, query, sizeof(query) - 1U, 1, 7);
    feed(&f, bytes, length);
    CHECK(f.identified == 0 && f.frames == 1 && f.reason == 2 && f.sequence == 7);
    CHECK(f.decoder.schema_errors == 1);
    bytes[length - 1U] ^= 1U;
    feed(&f, bytes, length);
    CHECK(f.identified == 0 && f.frames == 1 && f.decoder.crc_errors == 1);
    valid_screen(&f); /* Schema-valid SCREEN also has a query-looking title. */
    CHECK(f.identified == 0);
    text(&f, query);
    CHECK(f.identified == 1);

    text(&f, "POS_IDENT");
    valid_screen(&f); /* Binary sync preempts a partial ASCII request. */
    text(&f, "invalid line without LF");
    valid_screen(&f); /* Binary sync also preempts discard-until-LF. */
    length = frame_bytes(bytes, screen, sizeof(screen) - 1U, 2, 9);
    feed(&f, bytes, length);
    CHECK(f.reason == 1 && f.sequence == 9 && f.identified == 1);
    valid_screen(&f);
    text(&f, query);
    CHECK(f.identified == 2);
}

static void test_timeout_reset_and_wrap(void)
{
    Fixture f;
    uint8_t bytes[BILL_FRAME_MAX];
    init(&f);
    text(&f, "POS_IDENTIFY 0123");
    f.now += BILL_FRAME_TIMEOUT_MS;
    bill_decoder_tick(&f.decoder, f.now);
    text(&f, query);
    CHECK(f.identified == 1);
    text(&f, "noise without LF");
    f.now += BILL_FRAME_TIMEOUT_MS;
    text(&f, query); /* feed itself expires the incomplete ASCII line. */
    CHECK(f.identified == 2);

    size_t length = frame_bytes(bytes, query, sizeof(query) - 1U, 1, 10);
    feed(&f, bytes, length - 2U); /* Complete query held inside incomplete frame. */
    CHECK(f.identified == 2 && f.frames == 0);
    f.now += BILL_FRAME_TIMEOUT_MS;
    bill_decoder_tick(&f.decoder, f.now);
    CHECK(f.identified == 2 && f.frames == 0 && f.decoder.timeouts == 1);
    valid_screen(&f);
    text(&f, query);
    CHECK(f.identified == 3);

    text(&f, "POS_IDENTIFY 0123");
    bill_decoder_reset(&f.decoder);
    text(&f, query);
    CHECK(f.identified == 4);
    feed(&f, bytes, 5);
    bill_decoder_reset(&f.decoder);
    valid_screen(&f);

    f.now = UINT32_MAX - 20U;
    text(&f, "POS_IDENT");
    f.now += BILL_FRAME_TIMEOUT_MS;
    text(&f, query);
    CHECK(f.identified == 5);
    valid_screen(&f);
}

static void test_formatter_bounds(void)
{
    uint8_t out[BILL_IDENTIFY_RESPONSE_LENGTH + 2U];
    memset(out, 0xCD, sizeof(out));
    CHECK(bill_identify_response(out + 1, nonce, uid) == BILL_IDENTIFY_RESPONSE_LENGTH);
    CHECK(out[0] == 0xCD && out[sizeof(out) - 1U] == 0xCD);
    CHECK(sizeof(identity) - 1U == BILL_IDENTIFY_RESPONSE_LENGTH);
    CHECK(memcmp(out + 1, identity, BILL_IDENTIFY_RESPONSE_LENGTH) == 0);
}

static void test_ccitt_false_reference(void)
{
    /* Independent CRC-16/CCITT-FALSE check value, shared with the Java wire contract.
     * Encoder/decoder round trips using bill_crc16 on both ends cannot catch this. */
    static const uint8_t reference[] = "123456789";
    CHECK(bill_crc16(reference, sizeof(reference) - 1U) == 0x29B1U);
}

static void test_portrait_detail_width(void)
{
    for (unsigned count = 28; count <= 29; ++count) {
        Fixture f;
        uint8_t bytes[BILL_FRAME_MAX];
        char line[29U * 3U + 1U], json[256];
        init(&f);
        for (unsigned i = 0; i < count; ++i) memcpy(line + i * 3U, "\xE1\xBA\xAF", 3);
        line[count * 3U] = '\0';
        int length = snprintf(json, sizeof(json),
            "{\"title\":\"Portrait\",\"status\":\"READY\",\"total\":\"1 VND\","
            "\"page\":1,\"pages\":1,\"lines\":[\"%s\"]}", line);
        CHECK(length > 0 && (size_t)length < sizeof(json));
        size_t size = frame_bytes(bytes, json, (size_t)length, 1, 28);
        feed(&f, bytes, size);
        CHECK(f.frames == 1 && f.reason == (count == 28 ? 0 : 2));
        if (count == 28) {
            CHECK(f.decoder.screen.lines[0].length == 28);
            CHECK(f.decoder.screen.lines[0].glyph[27] == 0x1EAFU);
        }
        valid_screen(&f);
    }
}

int main(void)
{
    test_ccitt_false_reference();
    test_portrait_detail_width();
    test_fragmented_identity();
    test_malformed_lines();
    test_binary_isolation();
    test_timeout_reset_and_wrap();
    test_formatter_bounds();
    puts("bill_protocol discovery regressions: PASS");
    return 0;
}

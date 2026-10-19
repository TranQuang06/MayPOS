/* Host: cc -std=c11 -Wall -Wextra -ICore/Inc tests/test_bill_protocol.c
 *       Core/Src/bill_protocol.c -o build/test_bill_protocol; run executable.
 * This test never opens COM ports, renders TFT or accesses hosted data. */
#include "bill_protocol.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>

static const char valid[] = "{\"title\":\"DH1\",\"status\":\"\\u0110\\u00e3 thanh to\\u00e1n\",\"total\":\"999.999.999.999 VND\",\"page\":1,\"pages\":2,\"lines\":[\"2 x C\\u00e0 ph\\u00ea s\\u1eefa\"]}";
static BillDecoder decoder;
static unsigned calls, screens, reasons[3];
static uint32_t last_sequence;
static void callback(void *context, uint32_t sequence, uint8_t reason, const BillScreen *screen)
{
    (void)context;
    assert(reason <= 2);
    ++calls; ++reasons[reason]; last_sequence = sequence;
    if (!reason) { assert(screen); ++screens; }
    else assert(!screen);
}
static size_t frame(uint8_t *out, const uint8_t *payload, size_t length, uint32_t sequence, uint8_t version, uint8_t type)
{
    out[0] = 0xA5; out[1] = 0x5A; out[2] = version; out[3] = type;
    for (unsigned i = 0; i < 4; ++i) out[4+i] = (uint8_t)(sequence >> (8*i));
    out[8] = (uint8_t)length; out[9] = (uint8_t)(length >> 8);
    memcpy(out+10, payload, length);
    uint16_t crc = bill_crc16(out+2, length+8);
    out[length+10] = (uint8_t)crc; out[length+11] = (uint8_t)(crc >> 8);
    return length+12;
}
static void feed(const uint8_t *bytes, size_t length, uint32_t now)
{
    for (size_t i = 0; i < length; ++i) bill_decoder_feed(&decoder, bytes[i], now);
}
static void rejected(const char *json)
{
    BillScreen screen;
    assert(!bill_parse_screen((const uint8_t *)json, strlen(json), &screen));
}
static void title_case(const char *title, int expected)
{
    char json[1024]; BillScreen screen;
    int n = snprintf(json, sizeof(json), "{\"lines\":[],\"pages\":1,\"title\":\"%s\",\"status\":\"\",\"page\":1,\"total\":\"\"}", title);
    assert(n > 0 && (size_t)n < sizeof(json));
    assert(bill_parse_screen((const uint8_t *)json, (size_t)n, &screen) == expected);
}
int main(void)
{
    BillScreen screen;
    uint8_t bytes[BILL_FRAME_MAX], second[BILL_FRAME_MAX], response[13];
    assert(bill_crc16((const uint8_t *)"123456789", 9) == 0x29B1);
    assert(bill_parse_screen((const uint8_t *)valid, strlen(valid), &screen));
    assert(screen.status.glyph[0] == 0x110 && screen.lines[0].glyph[12] == 0x1EEF);
    assert(screen.page == 1 && screen.pages == 2 && screen.line_count == 1);
    title_case("\\\"\\\\\\/", 1);
    title_case("\\uD83D\\uDE00", 1);
    title_case("\xF0\x9F\x98\x80", 1);
    title_case("\xC4\x90\xE1\xBA\xB7ng", 1);
    title_case("\\uD800", 0); title_case("\\uDC00", 0);
    title_case("\\uD800\\u0041", 0); title_case("\\uD800\\uD800", 0);
    title_case("\xC0\xAF", 0); title_case("\xED\xA0\x80", 0);
    title_case("\xF4\x90\x80\x80", 0); title_case("\xE2\x82", 0);
    title_case("\x80", 0); title_case("\\q", 0); title_case("\\u00xz", 0);
    title_case("\\n", 0); title_case("\\r", 0); title_case("\\t", 0);
    title_case("\\b", 0); title_case("\\f", 0); title_case("\\u0000", 0);
    title_case("\\u007f", 0); title_case("\xC2\x85", 0);
    char long_title[42]; memset(long_title, 'A', 40); long_title[40] = 0;
    title_case(long_title, 1); long_title[40] = 'A'; long_title[41] = 0; title_case(long_title, 0);
    rejected("{}"); rejected("[]"); rejected("null");
    rejected("{\"title\":\"\",\"title\":\"\",\"status\":\"\",\"total\":\"\",\"page\":1,\"pages\":1,\"lines\":[]}");
    rejected("{\"title\":\"\",\"status\":\"\",\"total\":\"\",\"page\":1,\"pages\":1,\"lines\":[],\"x\":0}");
    rejected("{\"title\":\"\",\"status\":\"\",\"total\":\"\",\"page\":0,\"pages\":1,\"lines\":[]}");
    rejected("{\"title\":\"\",\"status\":\"\",\"total\":\"\",\"page\":2,\"pages\":1,\"lines\":[]}");
    rejected("{\"title\":\"\",\"status\":\"\",\"total\":\"\",\"page\":1.0,\"pages\":1,\"lines\":[]}");
    rejected("{\"title\":\"\",\"status\":\"\",\"total\":\"\",\"page\":01,\"pages\":1,\"lines\":[]}");
    rejected("{\"title\":\"\",\"status\":\"\",\"total\":\"\",\"page\":65536,\"pages\":65535,\"lines\":[]}");
    rejected("{\"title\":\"\",\"status\":\"\",\"total\":\"\",\"page\":1,\"pages\":1,\"lines\":[\"123456789012345678901\"]}");
    rejected("{\"title\":\"\",\"status\":\"\",\"total\":\"\",\"page\":1,\"pages\":1,\"lines\":[\"\",\"\",\"\",\"\",\"\",\"\",\"\",\"\",\"\",\"\",\"\"]}");
    rejected("{\"title\":\"\",\"status\":\"\",\"total\":\"\",\"page\":1,\"pages\":1,\"lines\":[],}");
    char trailing[512]; snprintf(trailing, sizeof(trailing), "%s null", valid); rejected(trailing);

    bill_decoder_init(&decoder, callback, NULL);
    size_t n = frame(bytes, (const uint8_t *)valid, strlen(valid), 0x87654321U, 1, 1);
    feed(bytes, 5, 0); assert(calls == 0);
    feed(bytes+5, n-5, 100); assert(screens == 1 && last_sequence == 0x87654321U);
    feed(bytes, n, 101); feed(bytes, n, 101); assert(screens == 3); /* duplicate sequence accepted */
    bytes[n-1] ^= 1; feed(bytes, n, 102); assert(calls == 3 && decoder.crc_errors == 1);
    bytes[n-1] ^= 1; feed(bytes, n, 103); assert(screens == 4);
    size_t bad = frame(second, (const uint8_t *)"{}", 2, 3, 1, 1);
    feed(second, bad, 104); assert(reasons[2] == 1);
    bad = frame(second, (const uint8_t *)valid, strlen(valid), 4, 2, 1);
    feed(second, bad, 105); assert(reasons[1] == 1);
    bad = frame(second, (const uint8_t *)valid, strlen(valid), 4, 1, 0x80);
    feed(second, bad, 106); assert(reasons[1] == 2);
    feed(bytes, 9, 200); bill_decoder_tick(&decoder, 699); assert(decoder.used == 9);
    bill_decoder_tick(&decoder, 700); assert(decoder.used == 0 && decoder.timeouts == 1);
    feed(bytes, n, 701); assert(screens == 5);
    feed(bytes, 5, 0xFFFFFF00U); bill_decoder_tick(&decoder, 0xF4U); assert(decoder.used == 0);
    uint8_t oversized[] = {0xA5,0x5A,1,1,0,0,0,0,1,0x10};
    feed(oversized, sizeof(oversized), 1000); feed(bytes,n,1000); assert(screens == 6 && decoder.length_errors == 1);
    /* A CRC-bad enclosing frame must not hide a complete subsequent sync/frame. */
    bad = frame(second, bytes, n, 7, 1, 1); second[bad-1] ^= 1;
    feed(second,bad,1001); assert(screens == 7);
    static uint8_t max_payload[BILL_PAYLOAD_MAX];
    memset(max_payload, ' ', sizeof(max_payload)); memcpy(max_payload, valid, strlen(valid));
    n = frame(bytes,max_payload,sizeof(max_payload),8,1,1);
    feed(bytes,n,1002); assert(screens == 8);
    /* In-range corrupted length must release a later good frame on timeout. */
    uint8_t incomplete[] = {0xA5,0x5A,1,1,0,0,0,0,0,0x10};
    n = frame(second, (const uint8_t *)valid, strlen(valid), 10, 1, 1);
    feed(incomplete, sizeof(incomplete), 1003); feed(second, n, 1003);
    assert(screens == 8);
    bill_decoder_tick(&decoder, 1503);
    assert(screens == 9 && decoder.used == 0 && last_sequence == 10);
    size_t r = bill_response(response,0x12345678U,0);
    assert(r == 12 && response[3] == 0x80 && response[4] == 0x78 && response[8] == 0);
    assert(bill_crc16(response+2,8) == (uint16_t)(response[10] | response[11]<<8));
    r = bill_response(response,9,2);
    assert(r == 13 && response[3] == 0x81 && response[8] == 1 && response[10] == 2);
    assert(bill_crc16(response+2,9) == (uint16_t)(response[11] | response[12]<<8));
    puts("bill_protocol: all behavioral checks passed");
    return 0;
}

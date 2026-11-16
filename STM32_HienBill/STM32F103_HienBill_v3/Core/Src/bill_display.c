#include "bill_display.h"
#include "bill_font.h"
#include "st7789.h"
#include <string.h>

#define RGB(hex) ((((hex) >> 8) & 0xF800U) | (((hex) >> 5) & 0x07E0U) | (((hex) >> 3) & 0x001FU))
enum {
    SURFACE = RGB(0xFFFFFFU), CANVAS = RGB(0xF3F6F8U),
    INK = RGB(0x182C35U), MUTED = RGB(0x566873U),
    BORDER = RGB(0xD1DDE2U), JADE = RGB(0x087F72U),
    JADE_LIGHT = RGB(0xE4F4EEU), DEEP = RGB(0x123E3AU),
    AMBER = RGB(0x9A5B08U), AMBER_LIGHT = RGB(0xFFF2DCU),
    ERROR_INK = RGB(0xAA303DU), ERROR_LIGHT = RGB(0xFCEEF0U)
};
typedef struct {
    const BillText *text;
    unsigned start, length;
    uint16_t x, y, color;
    uint8_t scale;
} TextRow;
enum {
    GLYPH_WIDTH = 8U, GLYPH_HEIGHT = 16U,
    TEXT_LEFT = 8U, TEXT_RIGHT = ST7789_WIDTH - TEXT_LEFT,
    TEXT_COLUMNS = (TEXT_RIGHT - TEXT_LEFT) / GLYPH_WIDTH
};
_Static_assert(TEXT_COLUMNS == BILL_LINE_COLUMNS,
               "TFT detail line contract must fill the portrait text area");
/* Eight rows retain the full wire protocol while fitting 20 KB SRAM. */
#define STRIPE_ROWS 8U
static uint16_t stripe[ST7789_WIDTH * STRIPE_ROWS];

static void append_ascii(BillText *text, const char *s)
{
    while (*s && text->length < 40) text->glyph[text->length++] = (uint8_t)*s++;
}
static void append_number(BillText *text, uint16_t number)
{
    char digits[5];
    unsigned n = 0;
    do { digits[n++] = (char)('0' + number % 10U); number /= 10U; } while (number);
    while (n) text->glyph[text->length++] = (uint8_t)digits[--n];
}

static int text_is(const BillText *text, const uint32_t *value, unsigned length)
{
    return text->length == length && memcmp(text->glyph, value, length * sizeof(*value)) == 0;
}

static void status_colors(const BillText *status, uint16_t *ink, uint16_t *background)
{
    static const uint32_t unknown[] = { 'C','h',0x01B0,'a',' ','r',0x00F5,' ','t','h','a','n','h',' ','t','o',0x00E1,'n' };
    static const uint32_t stale[] = { 'M',0x1EA5,'t',' ','k',0x1EBF,'t',' ','n',0x1ED1,'i',' ','P','O','S' };
    *ink = DEEP;
    *background = JADE_LIGHT;
    if (text_is(status, unknown, sizeof(unknown) / sizeof(*unknown))) {
        *ink = AMBER;
        *background = AMBER_LIGHT;
    } else if (text_is(status, stale, sizeof(stale) / sizeof(*stale))) {
        *ink = ERROR_INK;
        *background = ERROR_LIGHT;
    }
}

static uint16_t background_at(uint16_t y, uint16_t status_background)
{
    if (y < 3U) return JADE;
    if (y == 43U || y == 103U || y == 264U) return BORDER;
    if (y >= 44U && y < 84U) return status_background;
    if (y >= 265U) return JADE_LIGHT;
    if (y >= 104U && ((y - 104U) / 16U) % 2U) return CANVAS;
    return SURFACE;
}

static void draw_row(const TextRow *row, unsigned top)
{
    unsigned height = GLYPH_HEIGHT * row->scale;
    if (row->y >= top + STRIPE_ROWS || row->y + height <= top) return;
    unsigned first = top > row->y ? top - row->y : 0U;
    unsigned end = top + STRIPE_ROWS < row->y + height ? top + STRIPE_ROWS - row->y : height;
    for (unsigned cell = 0; cell < row->length; ++cell) {
        const uint8_t *bitmap = bill_font_glyph(row->text->glyph[row->start + cell]);
        for (unsigned y = first; y < end; ++y) {
            uint16_t *pixel = stripe + (row->y + y - top) * ST7789_WIDTH + row->x + cell * GLYPH_WIDTH * row->scale;
            for (unsigned x = 0; x < GLYPH_WIDTH * row->scale; ++x)
                if (bitmap[y / row->scale] & (0x80U >> (x / row->scale))) pixel[x] = row->color;
        }
    }
}

void bill_display_screen(const BillScreen *screen)
{
    static const BillText detail = { { 'C','h','i',' ','t','i',0x1EBF,'t' }, 8 };
    static const BillText total_label = { { 'T',0x1ED5,'n','g',' ','t','i',0x1EC1,'n' }, 9 };
    static const BillText currency = { { 'V','N','D' }, 3 };
    BillText page = { {0}, 0 };
    TextRow rows[20];
    unsigned count = 0;
    uint16_t status_ink, status_background;
    status_colors(&screen->status, &status_ink, &status_background);
    append_number(&page, screen->page);
    append_ascii(&page, "/");
    append_number(&page, screen->pages);
    for (unsigned start = 0; start < screen->title.length; start += TEXT_COLUMNS) {
        unsigned length = screen->title.length - start;
        if (length > TEXT_COLUMNS) length = TEXT_COLUMNS;
        rows[count++] = (TextRow){ &screen->title, start, length, TEXT_LEFT,
            (uint16_t)(screen->title.length <= TEXT_COLUMNS ? 14U : 6U + start / TEXT_COLUMNS * GLYPH_HEIGHT), DEEP, 1 };
    }
    for (unsigned start = 0; start < screen->status.length; start += TEXT_COLUMNS) {
        unsigned length = screen->status.length - start;
        if (length > TEXT_COLUMNS) length = TEXT_COLUMNS;
        rows[count++] = (TextRow){ &screen->status, start, length, TEXT_LEFT,
            (uint16_t)(screen->status.length <= TEXT_COLUMNS ? 56U : 48U + start / TEXT_COLUMNS * GLYPH_HEIGHT), status_ink, 1 };
    }
    rows[count++] = (TextRow){ &detail, 0, detail.length, TEXT_LEFT, 86, MUTED, 1 };
    rows[count++] = (TextRow){ &page, 0, page.length, (uint16_t)(TEXT_RIGHT - page.length * GLYPH_WIDTH), 86, MUTED, 1 };
    for (unsigned i = 0; i < screen->line_count; ++i)
        rows[count++] = (TextRow){ &screen->lines[i], 0, screen->lines[i].length, TEXT_LEFT, (uint16_t)(104U + GLYPH_HEIGHT * i), INK, 1 };
    rows[count++] = (TextRow){ &total_label, 0, total_label.length, TEXT_LEFT, 267, DEEP, 1 };
    unsigned amount_length = screen->total.length;
    if (amount_length >= 4U && screen->total.glyph[amount_length - 4U] == ' ' &&
        screen->total.glyph[amount_length - 3U] == 'V' && screen->total.glyph[amount_length - 2U] == 'N' &&
        screen->total.glyph[amount_length - 1U] == 'D') {
        amount_length -= 4U;
        rows[count++] = (TextRow){ &currency, 0, currency.length, (uint16_t)(TEXT_RIGHT - currency.length * GLYPH_WIDTH), 267, JADE, 1 };
    }
    if (amount_length <= TEXT_COLUMNS) {
        uint8_t scale = amount_length <= TEXT_COLUMNS / 2U ? 2U : 1U;
        rows[count++] = (TextRow){ &screen->total, 0, amount_length, (uint16_t)(TEXT_RIGHT - amount_length * GLYPH_WIDTH * scale),
            (uint16_t)(scale == 2U ? 284U : 292U), DEEP, scale };
    } else {
        rows[count++] = (TextRow){ &screen->total, 0, TEXT_COLUMNS, TEXT_LEFT, 284, DEEP, 1 };
        rows[count++] = (TextRow){ &screen->total, TEXT_COLUMNS, amount_length - TEXT_COLUMNS, TEXT_LEFT, 300, DEEP, 1 };
    }
    for (uint16_t top = 0; top < ST7789_HEIGHT; top += STRIPE_ROWS) {
        for (unsigned y = 0; y < STRIPE_ROWS; ++y) {
            uint16_t background = background_at((uint16_t)(top + y), status_background);
            for (unsigned x = 0; x < ST7789_WIDTH; ++x) stripe[y * ST7789_WIDTH + x] = background;
        }
        for (unsigned n = 0; n < count; ++n) draw_row(&rows[n], top);
        ST7789_BlitStripe(top, STRIPE_ROWS, stripe);
        /* Single stripe buffer: never overwrite memory while DMA reads it. */
        ST7789_WaitTransfer();
    }
}

void bill_display_waiting(void)
{
    static const BillScreen screen = {
        .title = { { 'M','a','y','P','o','s' }, 6 },
        .status = { { 'C','h',0x1EDD,' ','k',0x1EBF,'t',' ','n',0x1ED1,'i',' ','P','O','S' }, 15 },
        .lines = { { { 'V','u','i',' ','l',0x00F2,'n','g',' ','m',0x1EDF,' ','P','O','S' }, 15 } },
        .page = 1, .pages = 1, .line_count = 1,
        .total = { { '0',' ','V','N','D' }, 5 }
    };
    bill_display_screen(&screen);
}

void bill_display_stale(void)
{
    static const BillScreen screen = {
        .title = { { 'M','a','y','P','o','s' }, 6 },
        .status = { { 'M',0x1EA5,'t',' ','k',0x1EBF,'t',' ','n',0x1ED1,'i',' ','P','O','S' }, 15 },
        .lines = { { { 'K','i',0x1EC3,'m',' ','t','r','a',' ','k',0x1EBF,'t',' ','n',0x1ED1,'i' }, 16 } },
        .total = { { '-','-' }, 2 },
        .page = 1, .pages = 1, .line_count = 1
    };
    bill_display_screen(&screen);
}

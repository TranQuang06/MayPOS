#ifndef BILL_FONT_H
#define BILL_FONT_H
#include <stddef.h>
#include <stdint.h>
/* 16 rows, MSB is leftmost pixel. Missing code point maps to '?'. */
const uint8_t *bill_font_glyph(uint32_t codepoint);
#endif

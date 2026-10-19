#include "benchmark.h"
#include "st7789.h"
#include <math.h>
#include <stdio.h>
#include <string.h>

#define W ST7789_WIDTH
#define H ST7789_HEIGHT
#define STRIPE 16
#define TOP 92
#define BOTTOM 230
#define BG 0x0843u
#define INK 0xEF7Du
#define MUTED 0x8492u
#define CYAN_INK 0x36DFu
#define GOLD 0xFE27u
#define CORAL 0xFB8Eu
#define PI 3.14159265358979323846f

volatile BenchmarkStats benchmark_stats;
static uint16_t buffers[2][W * STRIPE];
static uint16_t *canvas;
static int stripe_y, stripe_rows;
static int16_t wave[256];
static uint16_t palette[256];
static uint8_t history[W - 16];
static unsigned history_head;
static uint32_t epoch, sample_tick, sample_frames;
static uint32_t render_acc, wait_acc;
static uint32_t phase;
static int cube_x[8], cube_y[8];
static char fps_label[24], frame_label[24], render_label[24], wait_label[24];
static char clock_label[24], spi_label[24], bandwidth_label[24];
static const char *const scenes[] = {"Vector tunnel", "FPU / wireframe", "RGB565 plasma"};

static uint16_t rgb(unsigned r, unsigned g, unsigned b)
{
    return (uint16_t)(((r & 248u) << 8) | ((g & 252u) << 3) | (b >> 3));
}

static void pixel(int x, int y, uint16_t color)
{
    if (x >= 0 && x < W && y >= stripe_y && y < stripe_y + stripe_rows)
        canvas[(y - stripe_y) * W + x] = color;
}

static void rect(int x, int y, int width, int height, uint16_t color)
{
    int left = x < 0 ? 0 : x, right = x + width > W ? W : x + width;
    int first = y < stripe_y ? stripe_y : y;
    int last = y + height > stripe_y + stripe_rows ? stripe_y + stripe_rows : y + height;
    for (int row = first; row < last; ++row)
        for (int col = left; col < right; ++col)
            canvas[(row - stripe_y) * W + col] = color;
}

static void line(int x0, int y0, int x1, int y1, uint16_t color)
{
    if ((y0 < stripe_y && y1 < stripe_y) ||
        (y0 >= stripe_y + stripe_rows && y1 >= stripe_y + stripe_rows)) return;
    int dx = x1 > x0 ? x1 - x0 : x0 - x1;
    int dy = y1 > y0 ? y0 - y1 : y1 - y0;
    int sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, err = dx + dy;
    for (;;) {
        pixel(x0, y0, color);
        if (x0 == x1 && y0 == y1) break;
        int twice = err * 2;
        if (twice >= dy) { err += dy; x0 += sx; }
        if (twice <= dx) { err += dx; y0 += sy; }
    }
}

static void text(int x, int y, const char *s, FontDef font, uint16_t color)
{
    if (y >= stripe_y + stripe_rows || y + font.height <= stripe_y) return;
    for (; *s; ++s, x += font.width) {
        unsigned ch = (unsigned char)*s;
        if (ch < 32 || ch > 126) ch = '?';
        for (int row = 0; row < font.height; ++row) {
            int yy = y + row;
            if (yy < stripe_y || yy >= stripe_y + stripe_rows) continue;
            uint16_t bits = font.data[(ch - 32) * font.height + row];
            for (int col = 0; col < font.width; ++col)
                if ((bits << col) & 0x8000u) pixel(x + col, yy, color);
        }
    }
}

static void prepare_cube(uint32_t elapsed)
{
    float t = (float)(elapsed % 60000u) * 0.001f;
    float a = sinf(t * 0.83f), b = cosf(t * 0.83f);
    float c = sinf(t * 0.57f), d = cosf(t * 0.57f);
    for (unsigned i = 0; i < 8; ++i) {
        float x = (i & 1u) ? 1.0f : -1.0f;
        float y = (i & 2u) ? 1.0f : -1.0f;
        float z = (i & 4u) ? 1.0f : -1.0f;
        float xx = x * b + z * a, zz = z * b - x * a;
        float yy = y * d - zz * c;
        float depth = 3.8f + y * c + zz * d;
        cube_x[i] = W / 2 + (int)(xx * 105.0f / depth);
        cube_y[i] = (TOP + BOTTOM) / 2 + (int)(yy * 105.0f / depth);
    }
}

static void scene_pixels(unsigned scene)
{
    int first = stripe_y < TOP ? TOP : stripe_y;
    int last = stripe_y + stripe_rows > BOTTOM ? BOTTOM : stripe_y + stripe_rows;
    for (int y = first; y < last; ++y) {
        for (int x = 0; x < W; ++x) {
            uint16_t color;
            if (scene == 2) {
                int v = wave[(x * 2 + phase) & 255u] +
                        wave[(y * 3 - phase) & 255u] +
                        wave[((x + y) * 2 + phase / 2) & 255u];
                color = palette[(unsigned)((v + 768) / 6) & 255u];
            } else {
                color = ((x % 22 == 0) || ((y - TOP) % 23 == 0)) ? 0x10E6u : 0x0863u;
            }
            canvas[(y - stripe_y) * W + x] = color;
        }
    }
}

static void tunnel(void)
{
    int cx = W / 2 + wave[(phase / 2) & 255u] / 20;
    int cy = (TOP + BOTTOM) / 2 + wave[(phase / 3 + 64) & 255u] / 24;
    for (int i = 0; i < 10; ++i) {
        unsigned depth = ((unsigned)i * 25u + phase) % 250u;
        int half = 4 + (int)(depth * depth / 700u);
        int hh = half * 3 / 4;
        uint16_t color = palette[(depth + 80u) & 255u];
        /* Limit the tunnel to the viewport; coordinates then stay bounded. */
        int left = cx - half, right = cx + half;
        int top = cy - hh < TOP ? TOP : cy - hh;
        int bottom = cy + hh >= BOTTOM ? BOTTOM - 1 : cy + hh;
        line(left, top, right, top, color);
        line(left, bottom, right, bottom, color);
        line(left, top, left, bottom, color);
        line(right, top, right, bottom, color);
    }
}

static void wireframe(void)
{
    for (unsigned i = 0; i < 8; ++i) {
        for (unsigned bit = 1; bit <= 4; bit <<= 1) {
            unsigned j = i ^ bit;
            if (j > i) line(cube_x[i], cube_y[i], cube_x[j], cube_y[j],
                            bit == 4 ? GOLD : CYAN_INK);
        }
        rect(cube_x[i] - 1, cube_y[i] - 1, 3, 3, INK);
    }
    for (unsigned i = 0; i < 48; ++i) {
        unsigned z = (i * 37u + phase * 3u) % 256u + 32u;
        int x = W / 2 + ((int)((i * 73u) % 191u) - 95) * 40 / (int)z;
        int y = (TOP + BOTTOM) / 2 + ((int)((i * 29u) % 127u) - 63) * 40 / (int)z;
        if (y >= TOP && y < BOTTOM) pixel(x, y, MUTED);
    }
}

static void overlay(unsigned scene, uint32_t elapsed)
{
    text(8, 7, "F411 / TFT", Font_11x18, INK);
    rect(W - 14, 11, 5, 5, ((elapsed / 400u) & 1u) ? CORAL : GOLD);
    text(8, 31, clock_label, Font_7x10, MUTED);
    text(8, 48, fps_label, Font_16x26, CYAN_INK);
    text(112, 48, "FPS", Font_7x10, INK);
    text(8, 78, frame_label, Font_7x10, MUTED);
    /* Opaque title strip is intentional: no clear/redraw flicker on the panel. */
    rect(0, TOP, W, 16, 0x10A5u);
    text(8, TOP + 3, scenes[scene], Font_7x10, INK);
    text(8, 237, render_label, Font_7x10, CYAN_INK);
    text(8, 251, wait_label, Font_7x10, GOLD);
    text(8, 267, bandwidth_label, Font_7x10, MUTED);
    for (int y = 282; y <= 294; y += 6) rect(8, y, W - 16, 1, 0x2127u);
    for (unsigned x = 0; x < W - 16; ++x) {
        unsigned v = history[(history_head + x) % (W - 16)];
        v /= 2u;
        if (v > 12u) v = 12u;
        rect(8 + (int)x, 294 - (int)v, 1, (int)v, v > 9u ? CORAL : CYAN_INK);
    }
    text(8, 300, spi_label, Font_7x10, MUTED);
    rect(0, H - 3, (int)((elapsed % 10000u) * W / 10000u), 3, GOLD);
}

void Benchmark_Init(void)
{
    CoreDebug->DEMCR |= CoreDebug_DEMCR_TRCENA_Msk;
    DWT->CYCCNT = 0;
    DWT->CTRL |= DWT_CTRL_CYCCNTENA_Msk;
    for (unsigned i = 0; i < 256; ++i) {
        wave[i] = (int16_t)(sinf((float)i * (2.0f * PI / 256.0f)) * 255.0f);
        unsigned r = (unsigned)(wave[i] + 255) / 2;
        unsigned g = (unsigned)(wave[(i + 85u) & 255u] + 255) / 2;
        unsigned b = (unsigned)(wave[(i + 170u) & 255u] + 255) / 2;
        palette[i] = rgb(r, g, b);
    }
    unsigned divider = 2u << ((ST7789_SPI_PORT.Init.BaudRatePrescaler >> 3) & 7u);
    uint32_t spi_khz = HAL_RCC_GetPCLK2Freq() / divider / 1000u;
    snprintf(clock_label, sizeof clock_label, "M4 %luMHz / %dx%d", (unsigned long)(SystemCoreClock / 1000000u), W, H);
    snprintf(spi_label, sizeof spi_label, "SPI %lu.%03luMHz DMA", (unsigned long)(spi_khz / 1000u), (unsigned long)(spi_khz % 1000u));
    strcpy(fps_label, "--.-");
    strcpy(frame_label, "Measuring full frames");
    strcpy(render_label, "Render: measuring");
    strcpy(wait_label, "Wait: measuring");
    bandwidth_label[0] = '\0';
    epoch = sample_tick = HAL_GetTick();
}

void Benchmark_Frame(void)
{
    uint32_t start = DWT->CYCCNT, render_cycles = 0, wait_cycles = 0;
    uint32_t elapsed = HAL_GetTick() - epoch;
    unsigned scene = (elapsed / 10000u) % 3u;
    phase = elapsed / 12u;
    prepare_cube(elapsed);
    render_cycles += DWT->CYCCNT - start;
    unsigned index = 0;
    for (int y = 0; y < H; y += STRIPE, index ^= 1u) {
        uint32_t mark = DWT->CYCCNT;
        stripe_y = y;
        stripe_rows = H - y < STRIPE ? H - y : STRIPE;
        canvas = buffers[index];
        for (int i = 0; i < W * stripe_rows; ++i) canvas[i] = BG;
        scene_pixels(scene);
        if (scene == 0) tunnel();
        if (scene == 1) wireframe();
        overlay(scene, elapsed);
        render_cycles += DWT->CYCCNT - mark;
        mark = DWT->CYCCNT;
        ST7789_WaitTransfer();
        ST7789_BlitStripe((uint16_t)y, (uint16_t)stripe_rows, canvas);
        wait_cycles += DWT->CYCCNT - mark;
    }
    uint32_t mark = DWT->CYCCNT;
    ST7789_WaitTransfer();
    wait_cycles += DWT->CYCCNT - mark;
    uint32_t cycles = DWT->CYCCNT - start;
    uint32_t cycles_per_us = SystemCoreClock / 1000000u;
    benchmark_stats.frames++;
    benchmark_stats.frame_us = cycles / cycles_per_us;
    benchmark_stats.scene = scene;
    render_acc += render_cycles / cycles_per_us;
    wait_acc += wait_cycles / cycles_per_us;
    ++sample_frames;
    uint32_t ms = benchmark_stats.frame_us / 2000u;
    history[history_head] = (uint8_t)(ms > 24u ? 24u : ms);
    history_head = (history_head + 1u) % (W - 16);
    uint32_t now = HAL_GetTick(), span = now - sample_tick;
    if (span >= 500u) {
        benchmark_stats.fps_x10 = sample_frames * 10000u / span;
        benchmark_stats.render_us = render_acc / sample_frames;
        benchmark_stats.wait_us = wait_acc / sample_frames;
        benchmark_stats.wire_kbytes_s = (uint32_t)((uint64_t)sample_frames * W * H * 2u / span);
        snprintf(fps_label, sizeof fps_label, "%lu.%lu", (unsigned long)(benchmark_stats.fps_x10 / 10u), (unsigned long)(benchmark_stats.fps_x10 % 10u));
        snprintf(frame_label, sizeof frame_label, "Frame %lu.%02lu ms", (unsigned long)(benchmark_stats.frame_us / 1000u), (unsigned long)((benchmark_stats.frame_us % 1000u) / 10u));
        snprintf(render_label, sizeof render_label, "Render %lu.%02lu ms", (unsigned long)(benchmark_stats.render_us / 1000u), (unsigned long)((benchmark_stats.render_us % 1000u) / 10u));
        snprintf(wait_label, sizeof wait_label, "Wait   %lu.%02lu ms", (unsigned long)(benchmark_stats.wait_us / 1000u), (unsigned long)((benchmark_stats.wait_us % 1000u) / 10u));
        snprintf(bandwidth_label, sizeof bandwidth_label, "%lu kB/s", (unsigned long)benchmark_stats.wire_kbytes_s);
        sample_tick = now;
        sample_frames = render_acc = wait_acc = 0;
    }
}

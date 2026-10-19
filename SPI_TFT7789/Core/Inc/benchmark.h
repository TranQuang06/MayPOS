#ifndef BENCHMARK_H
#define BENCHMARK_H

#include <stdint.h>

/*
 * Autonomous full-screen renderer: 10 s tunnel, 10 s FPU wireframe, 10 s plasma.
 * Call Init after the TFT initialization, then Frame continuously without delay.
 * Requires the existing 172x320 portrait configuration and a 3.3 V board supply.
 *
 * Live debugger telemetry (also shown on the TFT):
 * fps_x10: completed full-screen updates per second, averaged over >=500 ms.
 * frame_us: latest frame including final DMA drain, not panel refresh rate.
 * render_us: average CPU-side rasterization time, overlapping DMA transmission.
 * wait_us: average blocking/command time; not total DMA wire time or CPU usage.
 * wire_kbytes_s: RGB565 payload only, decimal kB/s; excludes window commands.
 * scene: 0 tunnel, 1 FPU wireframe, 2 plasma. Graph scale: 4 ms per pixel.
 *
 * CPU runs at its rated 100 MHz using HSI; no crystal assumption, USB not used.
 * SPI speed is selected by ST7789_SPI_PRESCALER in st7789.h:
 * /8 = 12.5 MHz rated-panel baseline; /4 = 25 MHz; default /2 = 50 MHz stress.
 * 25/50 MHz exceed the ST7789V 66 ns write-clock specification. A completed
 * transfer cannot detect display corruption: inspect the physical panel.
 * Keep wires short and ground solid. Return to /8 if pixels/lines corrupt.
 * No TE signal is wired; double stripe buffers avoid clear/redraw flicker,
 * but do not provide panel-vblank synchronization or guarantee tear-free scan.
 * The workloads measure this renderer + SPI path, not a standardized CPU score.
 * Reference: https://dl.espressif.com/dl/schematics/ST7789V_SPEC_V1.0.pdf
 */
typedef struct {
    uint32_t frames;
    uint32_t fps_x10;
    uint32_t frame_us;
    uint32_t render_us;
    uint32_t wait_us;
    uint32_t wire_kbytes_s;
    uint32_t scene;
} BenchmarkStats;

extern volatile BenchmarkStats benchmark_stats;
void Benchmark_Init(void);
void Benchmark_Frame(void);

#endif

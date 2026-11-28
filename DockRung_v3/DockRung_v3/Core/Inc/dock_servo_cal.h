#ifndef DOCK_SERVO_CAL_H
#define DOCK_SERVO_CAL_H
#include "dock_core.h"

/* Unloaded positional SG90 setup, not a full-travel/angle specification.
 * No output at boot; each released/debounced press moves 100us within this
 * conservative starting window. Never widen it without measuring the servo. */
#define DOCK_SERVO_CAL_MIN_US 1000u
#define DOCK_SERVO_CAL_MAX_US 2000u
#define DOCK_SERVO_CAL_STEP_US 100u
#define DOCK_SERVO_CAL_IDLE_MS 1000u

typedef struct {
    const DockIo *io;
    uint32_t changed, output_at;
    uint16_t pulse;
    uint8_t raw, stable;
    bool armed, output_on;
} DockServoCal;

/* Read-only observations for CubeIDE Live Expressions. Changing these in the
 * debugger does not command the servo. Software timeout requires a running CPU. */
extern volatile uint16_t dock_servo_cal_pulse_us;
extern volatile bool dock_servo_cal_output_on;
void dock_servo_cal_init(DockServoCal *, const DockIo *, uint32_t now);
void dock_servo_cal_tick(DockServoCal *, uint32_t now, const bool button_low[2]);
#endif

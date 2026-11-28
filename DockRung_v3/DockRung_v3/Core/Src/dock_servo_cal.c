#include "dock_servo_cal.h"

volatile uint16_t dock_servo_cal_pulse_us;
volatile bool dock_servo_cal_output_on;
static void output(DockServoCal *s, bool on) {
    s->io->servo(s->io->context, 1, on ? s->pulse : 0);
    s->io->led(s->io->context, 1, on);
    s->output_on = on;
    dock_servo_cal_output_on = on;
}

void dock_servo_cal_init(DockServoCal *s, const DockIo *io, uint32_t now) {
    /* Initial stable=both pressed forces a complete released/debounced state
     * before accepting a press, including when a button is held during reset. */
    *s = (DockServoCal){.io=io, .changed=now, .pulse=1500, .raw=3, .stable=3};
    dock_servo_cal_pulse_us = s->pulse;
    output(s, false);
    io->servo(io->context, 2, 0);
    io->led(io->context, 2, false);
    io->buzzer(io->context, false);
}

void dock_servo_cal_tick(DockServoCal *s, uint32_t now, const bool button[2]) {
    uint8_t raw = (button[0] ? 1u : 0u) | (button[1] ? 2u : 0u);
    if (raw == 3) {
        /* Emergency off is immediate; never interpret releasing one of the
         * two buttons as another step. Both must first be released for 30ms. */
        if (s->output_on) output(s, false);
        s->armed = false;
    }
    if (raw != s->raw) { s->raw = raw; s->changed = now; }
    if (!raw && (uint32_t)(now-s->changed) >= 30u) s->armed = true;
    if (raw != s->stable && (uint32_t)(now-s->changed) >= 30u) {
        s->stable = raw;
        if (raw) {
            bool step = s->armed && raw != 3;
            s->armed = false;
            if (step) {
                uint16_t pulse = s->pulse;
                if (raw == 1 && pulse > DOCK_SERVO_CAL_MIN_US) pulse -= DOCK_SERVO_CAL_STEP_US;
                if (raw == 2 && pulse < DOCK_SERVO_CAL_MAX_US) pulse += DOCK_SERVO_CAL_STEP_US;
                if (pulse != s->pulse) {
                    s->pulse = pulse;
                    dock_servo_cal_pulse_us = pulse;
                    s->output_at = now;
                    output(s, true);
                }
            }
        }
    }
    /* A held or bouncing button cannot renew power. No automatic sweep,
     * return motion, RF, UART processing, or flash persistence in this mode. */
    if (s->output_on && (uint32_t)(now-s->output_at) >= DOCK_SERVO_CAL_IDLE_MS)
        output(s, false);
}

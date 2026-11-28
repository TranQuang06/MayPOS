#include "dock_servo_cal.h"
#include <assert.h>
#include <stdio.h>

typedef struct {
    DockServoCal cal;
    DockIo io;
    uint32_t now;
    uint16_t pulse;
    bool led;
} Rig;
static void servo(void *ctx, uint8_t card, uint16_t pulse) {
    Rig *r = ctx;
    assert(card == 1 || card == 2);
    if (card == 2) { assert(pulse == 0); return; }
    assert(!pulse || (pulse >= 1000 && pulse <= 2000));
    r->pulse = pulse;
}
static void led(void *ctx, uint8_t card, bool on) {
    Rig *r = ctx;
    if (card == 2) assert(!on);
    else r->led = on;
}
static void buzzer(void *ctx, bool on) { (void)ctx; assert(!on); }
static void init(Rig *r, uint32_t now) {
    *r = (Rig){.now=now};
    r->io = (DockIo){.servo=servo, .led=led, .buzzer=buzzer, .context=r};
    dock_servo_cal_init(&r->cal, &r->io, now);
    assert(!r->pulse && !r->led && !dock_servo_cal_output_on);
}
static void tick(Rig *r, uint32_t ms, unsigned buttons) {
    bool b[2] = {(buttons & 1u) != 0, (buttons & 2u) != 0};
    r->now += ms;
    dock_servo_cal_tick(&r->cal, r->now, b);
    assert(r->led == (r->pulse != 0));
    assert(dock_servo_cal_output_on == (r->pulse != 0));
}
static void release(Rig *r) { tick(r, 0, 0); tick(r, 30, 0); }
static void press(Rig *r, unsigned buttons) { tick(r, 0, buttons); tick(r, 30, buttons); }
static void step(Rig *r, unsigned button) { release(r); press(r, button); }

static void boot_and_hold(void) {
    Rig r; init(&r, 100);
    press(&r, 1); tick(&r, 5000, 1);
    assert(!r.pulse && dock_servo_cal_pulse_us == 1500);
    release(&r);
    tick(&r, 0, 1); tick(&r, 29, 1);
    assert(!r.pulse);
    tick(&r, 1, 1);
    assert(r.pulse == 1400 && dock_servo_cal_pulse_us == 1400);
    tick(&r, 999, 1); assert(r.pulse == 1400);
    tick(&r, 1, 1); assert(!r.pulse);
    tick(&r, 5000, 1); assert(!r.pulse && dock_servo_cal_pulse_us == 1400);
    step(&r, 1); assert(r.pulse == 1300);
    puts("PASS boot-held button ignored; 30ms debounce; one step per press; held button times out at 1000ms");
}
static void bounce_and_stop(void) {
    Rig r; init(&r, 0); release(&r);
    for (unsigned i=0; i<8; ++i) { tick(&r, 10, 1); tick(&r, 10, 0); }
    assert(!r.pulse && dock_servo_cal_pulse_us == 1500);
    release(&r); press(&r, 2); assert(r.pulse == 1600);
    tick(&r, 1, 3); assert(!r.pulse);
    press(&r, 1); assert(!r.pulse && dock_servo_cal_pulse_us == 1600);
    step(&r, 1); assert(r.pulse == 1500);
    release(&r); tick(&r, 1, 3); assert(!r.pulse);
    /* Stop shorter than debounce still requires and accepts a clean release. */
    release(&r); press(&r, 2); assert(r.pulse == 1600);
    puts("PASS bounce ignored; both buttons stop immediately; partial release never moves; clean release rearms");
}
static void limits(void) {
    Rig r; init(&r, 0);
    for (unsigned i=0; i<6; ++i) step(&r, 1);
    assert(dock_servo_cal_pulse_us == 1000);
    /* Pressing against a limit must not refresh the active-output timer. */
    tick(&r, 1000, 1); assert(!r.pulse);
    step(&r, 1); assert(!r.pulse && dock_servo_cal_pulse_us == 1000);
    for (unsigned i=0; i<11; ++i) step(&r, 2);
    assert(dock_servo_cal_pulse_us == 2000);
    tick(&r, 1000, 2); assert(!r.pulse);
    step(&r, 2); assert(!r.pulse && dock_servo_cal_pulse_us == 2000);
    step(&r, 1); assert(r.pulse == 1900);
    puts("PASS bounded 1000..2000us; no wrap/limit re-energize; slot 2 never receives PWM");
}
static void timer_wrap(void) {
    Rig r; init(&r, UINT32_MAX-100u);
    step(&r, 2); assert(r.pulse == 1600);
    tick(&r, 999, 2); assert(r.pulse == 1600);
    tick(&r, 1, 2); assert(!r.pulse);
    puts("PASS auto-off across uint32 tick wrap");
}
int main(void) {
    boot_and_hold(); bounce_and_stop(); limits(); timer_wrap();
    puts("SG90 slot-1 maintenance safety tests PASS (software only, no physical servo)");
    return 0;
}

#ifndef DOCK_SERVO_CONFIG_H
#define DOCK_SERVO_CONFIG_H
#include "dock_core.h"

/* 0 = normal dock; 1 = isolated SG90 slot-1 PWM calibration.
 * Restore 0 and rebuild/reflash before operating the POS. Build-script
 * -ServoCalibration overrides this without editing the header. */
#ifndef DOCK_SERVO_CALIBRATION_MODE
#define DOCK_SERVO_CALIBRATION_MODE 0
#endif
#if DOCK_SERVO_CALIBRATION_MODE != 0 && DOCK_SERVO_CALIBRATION_MODE != 1
#error "DOCK_SERVO_CALIBRATION_MODE must be 0 or 1"
#endif

/* Positional servo (SG90 180 degrees), NOT continuous-rotation speed control.
 * Two pulse widths select two positions; time does not determine the angle.
 * Operator-owned mechanical calibration, never supplied by cloud commands.
 * Set calibrated=true ONLY after measuring this exact slot/servo mechanism.
 * rest_us/push_us are measured pulses in a 20000us period.
 * hold_ms includes push travel AND holding (no extra push-travel interval).
 * retract_ms/settle_ms are finite measured times. Human pickup has no deadline;
 * completion of this finite cycle does not prove the card was removed.
 * The ESP final RESULT timeout must exceed hold_ms+retract_ms+settle_ms plus
 * RF/UART budget; its default timeout is 30000ms. Normal boot homes at rest_us.
 * Zero values below intentionally fail calibration validation, never serve as
 * guessed servo endpoints or timing. CALL/STOP remain available without PWM.
 */
#if !DOCK_SERVO_CALIBRATION_MODE
static const DockServoConfig dock_servo_config[2] = {
    { .calibrated=true, .rest_us=2000, .push_us=1000, .hold_ms=10000,
      .retract_ms=1000, .settle_ms=100 },
	  { .calibrated=true, .rest_us=2000, .push_us=1000, .hold_ms=10000,
	    .retract_ms=1000, .settle_ms=100 }
};
#endif
#endif

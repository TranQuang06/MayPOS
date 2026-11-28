/* STM8S103F3P6 / STVD + Cosmic. Drivers retain TheRung_v2's SPI,
 * register verification, bounded waits and STOP servicing conventions.
 * Header implementations keep the existing main.o-only STVD link layout.
 */
#include "card_hal.h"

void main(void)
{
    card_init(&card);
    board_init();
    radio_init();
    while (1) {
        service();
        led_service();
        radio_service();
    }
}

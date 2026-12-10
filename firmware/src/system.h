#ifndef SYSTEM_H
#define SYSTEM_H

#include <stdbool.h>
#include <stdint.h>

void system_clock_init(void);
void systick_init(void);
uint32_t millis(void);

/* true once 'interval' ms have passed since *last; then moves *last forward. */
static inline bool every_ms(uint32_t *last, uint32_t interval)
{
    uint32_t now = millis();
    if ((uint32_t)(now - *last) < interval) return false;
    *last = now;
    return true;
}

bool system_reset_was_watchdog(void);
void watchdog_init(void);
void watchdog_feed(void);

#endif

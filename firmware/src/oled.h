#ifndef OLED_H
#define OLED_H

#include <stdbool.h>
#include <stdint.h>

typedef struct {
    int32_t temp_tenths;
    bool temp_valid;
    int32_t limit;
    bool alarm;
    bool lamp, plug, door_open;
    bool show_lock, locked;
    bool show_motion, motion;
    int32_t light;          /* -1 when not fitted */
    int32_t gas;            /* -1 when not fitted */
    bool gas_alarm;
} oled_state_t;

bool oled_init(void);                        /* true when a display answered */
bool oled_present(void);
void oled_show(const oled_state_t *st);      /* redraws the frame buffer */
void oled_poll(void);                        /* sends at most one page per call */

#endif

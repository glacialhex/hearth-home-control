#ifndef IO_H
#define IO_H

#include <stdbool.h>
#include <stdint.h>

typedef enum { RELAY_LAMP = 0, RELAY_PLUG = 1 } relay_t;

#define BTN_SW1 0x1u   /* PF4, left button  -> toggles lamp */
#define BTN_SW2 0x2u   /* PF0, right button -> toggles plug */

void io_init(void);

void relay_set(relay_t r, bool on);
bool relay_get(relay_t r);

bool door_is_open(void);                 /* last debounced state */
bool door_poll(bool *is_open);           /* true when the debounced state changed */

uint32_t buttons_poll(void);             /* bitmask of BTN_* pressed since last call */
bool pir_poll(bool *motion);             /* true when the motion state changed */
bool pir_motion(void);

void leds_show(bool lamp, bool plug, bool alarm);
void buzzer_update(bool alarm, bool urgent);   /* call every loop; urgent = fast beep (gas) */
void buzzer_chirp(uint32_t ms);

#endif

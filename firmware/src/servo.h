#ifndef SERVO_H
#define SERVO_H

#include <stdbool.h>

void servo_init(void);          /* moves to the unlocked position */
void servo_set(bool locked);
bool servo_locked(void);
void servo_poll(void);          /* stops the pulses once the move is done */

#endif

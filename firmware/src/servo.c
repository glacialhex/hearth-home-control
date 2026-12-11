/*
 * servo.c - SG90 door latch on PB4 (M0PWM2 = PWM0 generator 1, output A).
 *
 * PWM clock = 80 MHz / 64 = 1.25 MHz, so 1 count = 0.8 us and a 20 ms frame
 * is 25000 counts. The generator counts down; the output goes low at LOAD and
 * high when the count passes CMPA, so the high time is CMPA counts.
 * After SERVO_HOLD_MS the output is switched off: a hobby servo holds its
 * position unpowered well enough for a latch, and it stops humming.
 */
#include "servo.h"
#include "config.h"
#include "system.h"
#include "tm4c123_regs.h"

#if FEATURE_SERVO

#define PB_SERVO   (1u << 4)
#define FRAME      25000u
#define US_TO_COUNTS(us) ((us) * 5u / 4u)

static bool s_locked;
static bool s_moving;
static uint32_t s_since;

void servo_init(void)
{
    SYSCTL_RCGCPWM_R  |= 0x01u;
    SYSCTL_RCGCGPIO_R |= 0x02u;
    while (!(SYSCTL_PRGPIO_R & 0x02u)) { }
    while (!(SYSCTL_PRPWM_R & 0x01u)) { }

    SYSCTL_RCC_R = (SYSCTL_RCC_R & ~SYSCTL_RCC_PWMDIV_M) | SYSCTL_RCC_USEPWMDIV | SYSCTL_RCC_PWMDIV_64;

    GPIO_AMSEL(GPIO_PORTB_BASE) &= ~PB_SERVO;
    GPIO_AFSEL(GPIO_PORTB_BASE) |= PB_SERVO;
    GPIO_PCTL(GPIO_PORTB_BASE)   = (GPIO_PCTL(GPIO_PORTB_BASE) & ~0x000F0000u) | 0x00040000u;
    GPIO_DEN(GPIO_PORTB_BASE)   |= PB_SERVO;

    PWM0_1_CTL_R  = 0;                                   /* down-count, stopped */
    PWM0_1_GENA_R = (0x3u << 6) | (0x2u << 2);           /* high on CMPA down, low on LOAD */
    PWM0_1_LOAD_R = FRAME - 1u;
    PWM0_1_CMPA_R = US_TO_COUNTS(SERVO_UNLOCKED_US);
    PWM0_1_CTL_R  = 1u;                                  /* run */

    servo_set(false);
}

void servo_set(bool locked)
{
    s_locked = locked;
    PWM0_1_CMPA_R = US_TO_COUNTS(locked ? SERVO_LOCKED_US : SERVO_UNLOCKED_US);
    PWM0_ENABLE_R |= 1u << 2;                            /* M0PWM2 on */
    s_moving = true;
    s_since = millis();
}

bool servo_locked(void) { return s_locked; }

void servo_poll(void)
{
    if (s_moving && millis() - s_since >= SERVO_HOLD_MS) {
        PWM0_ENABLE_R &= ~(1u << 2);
        s_moving = false;
    }
}

#else

void servo_init(void) { }
void servo_set(bool locked) { (void)locked; }
bool servo_locked(void) { return false; }
void servo_poll(void) { }

#endif

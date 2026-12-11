/*
 * io.c - digital I/O.
 *
 *   PA2  lamp relay IN         (output)
 *   PA3  plug relay IN         (output)
 *   PA4  magnetic door switch  (input, pull-up, interrupt on both edges)
 *   PA5  PIR motion sensor     (input, pull-down)        [extra]
 *   PA6  active buzzer         (output)                  [extra]
 *   PF1/PF2/PF3 on-board red/blue/green LED              [extra]
 *   PF4/PF0 on-board SW1/SW2                             [extra]
 */
#include "io.h"
#include "config.h"
#include "system.h"
#include "tm4c123_regs.h"

#define PA_LAMP   (1u << 2)
#define PA_PLUG   (1u << 3)
#define PA_DOOR   (1u << 4)
#define PA_PIR    (1u << 5)
#define PA_BUZZER (1u << 6)

#define PF_SW2    (1u << 0)
#define PF_RED    (1u << 1)
#define PF_BLUE   (1u << 2)
#define PF_GREEN  (1u << 3)
#define PF_SW1    (1u << 4)

static bool s_relay[2];

static volatile bool s_door_edge;
static volatile uint32_t s_door_edge_ms;
static bool s_door_open;
static uint32_t s_door_check_ms;

/* ---------------------------------------------------------------- init */

void io_init(void)
{
    SYSCTL_RCGCGPIO_R |= 0x01u | 0x20u;                 /* ports A and F */
    while ((SYSCTL_PRGPIO_R & 0x21u) != 0x21u) { }

    /* Relays: set the OFF level before the pins become outputs, so nothing clicks at reset. */
    uint32_t relays = PA_LAMP | PA_PLUG;
    GPIO_AMSEL(GPIO_PORTA_BASE) &= ~relays;
    GPIO_AFSEL(GPIO_PORTA_BASE) &= ~relays;
    GPIO_PCTL(GPIO_PORTA_BASE)  &= ~0x0000FF00u;
#if RELAY_ACTIVE_LOW
    GPIO_BITS(GPIO_PORTA_BASE, relays) = relays;        /* released = OFF */
    GPIO_ODR(GPIO_PORTA_BASE) |= relays;                /* open-drain */
#else
    GPIO_BITS(GPIO_PORTA_BASE, relays) = 0;             /* low = OFF */
    GPIO_ODR(GPIO_PORTA_BASE) &= ~relays;
#endif
    GPIO_DR8R(GPIO_PORTA_BASE) |= relays;               /* 8 mA for the opto LED */
    GPIO_DEN(GPIO_PORTA_BASE)  |= relays;
    GPIO_DIR(GPIO_PORTA_BASE)  |= relays;

    /* Door switch on PA4: input, pull-up, interrupt on both edges. */
    GPIO_AMSEL(GPIO_PORTA_BASE) &= ~PA_DOOR;
    GPIO_AFSEL(GPIO_PORTA_BASE) &= ~PA_DOOR;
    GPIO_PCTL(GPIO_PORTA_BASE)  &= ~0x000F0000u;
    GPIO_DIR(GPIO_PORTA_BASE)   &= ~PA_DOOR;
    GPIO_PUR(GPIO_PORTA_BASE)   |= PA_DOOR;
    GPIO_DEN(GPIO_PORTA_BASE)   |= PA_DOOR;
    GPIO_IS(GPIO_PORTA_BASE)    &= ~PA_DOOR;            /* edge sensitive */
    GPIO_IBE(GPIO_PORTA_BASE)   |= PA_DOOR;             /* both edges */
    GPIO_ICR(GPIO_PORTA_BASE)    = PA_DOOR;
    GPIO_IM(GPIO_PORTA_BASE)    |= PA_DOOR;
    nvic_enable(IRQ_GPIOA);

#if FEATURE_PIR
    GPIO_AMSEL(GPIO_PORTA_BASE) &= ~PA_PIR;
    GPIO_AFSEL(GPIO_PORTA_BASE) &= ~PA_PIR;
    GPIO_DIR(GPIO_PORTA_BASE)   &= ~PA_PIR;
    GPIO_PDR(GPIO_PORTA_BASE)   |= PA_PIR;              /* reads 0 when nothing is connected */
    GPIO_DEN(GPIO_PORTA_BASE)   |= PA_PIR;
#endif

#if FEATURE_BUZZER
    GPIO_AMSEL(GPIO_PORTA_BASE) &= ~PA_BUZZER;
    GPIO_AFSEL(GPIO_PORTA_BASE) &= ~PA_BUZZER;
    GPIO_BITS(GPIO_PORTA_BASE, PA_BUZZER) = 0;
    GPIO_DEN(GPIO_PORTA_BASE)   |= PA_BUZZER;
    GPIO_DIR(GPIO_PORTA_BASE)   |= PA_BUZZER;
#endif

#if FEATURE_ONBOARD_IO
    GPIO_LOCK(GPIO_PORTF_BASE) = GPIO_LOCK_KEY;         /* PF0 is locked (NMI) by default */
    GPIO_CR(GPIO_PORTF_BASE)  |= PF_SW2;
    uint32_t leds = PF_RED | PF_BLUE | PF_GREEN;
    uint32_t sws  = PF_SW1 | PF_SW2;
    GPIO_AMSEL(GPIO_PORTF_BASE) &= ~(leds | sws);
    GPIO_AFSEL(GPIO_PORTF_BASE) &= ~(leds | sws);
    GPIO_PCTL(GPIO_PORTF_BASE)  &= ~0x000FFFFFu;
    GPIO_BITS(GPIO_PORTF_BASE, leds) = 0;
    GPIO_DIR(GPIO_PORTF_BASE)   = (GPIO_DIR(GPIO_PORTF_BASE) | leds) & ~sws;
    GPIO_PUR(GPIO_PORTF_BASE)  |= sws;
    GPIO_DEN(GPIO_PORTF_BASE)  |= leds | sws;
#endif

    s_door_open = (GPIO_BITS(GPIO_PORTA_BASE, PA_DOOR) ? 1 : 0) != DOOR_CLOSED_LEVEL;
    s_door_check_ms = millis();
}

/* ---------------------------------------------------------------- relays */

void relay_set(relay_t r, bool on)
{
    uint32_t pin = (r == RELAY_LAMP) ? PA_LAMP : PA_PLUG;
#if RELAY_ACTIVE_LOW
    GPIO_BITS(GPIO_PORTA_BASE, pin) = on ? 0 : pin;
#else
    GPIO_BITS(GPIO_PORTA_BASE, pin) = on ? pin : 0;
#endif
    s_relay[r] = on;
}

bool relay_get(relay_t r)
{
    return s_relay[r];
}

/* ---------------------------------------------------------------- door */

void GPIOA_Handler(void)
{
    uint32_t mis = GPIO_MIS(GPIO_PORTA_BASE);
    GPIO_ICR(GPIO_PORTA_BASE) = mis;
    if (mis & PA_DOOR) {
        s_door_edge_ms = millis();   /* every bounce restarts the quiet-time window */
        s_door_edge = true;
    }
}

static bool door_read_open(void)
{
    uint32_t level = GPIO_BITS(GPIO_PORTA_BASE, PA_DOOR) ? 1u : 0u;
    return level != DOOR_CLOSED_LEVEL;
}

bool door_is_open(void)
{
    return s_door_open;
}

bool door_poll(bool *is_open)
{
    uint32_t now = millis();
    bool check = false;

    if (s_door_edge) {
        if ((uint32_t)(now - s_door_edge_ms) >= DOOR_DEBOUNCE_MS) {
            s_door_edge = false;
            check = true;
        }
    } else if ((uint32_t)(now - s_door_check_ms) >= 250u) {
        check = true;                /* safety net in case an edge was missed */
    }
    if (!check) return false;

    s_door_check_ms = now;
    bool open = door_read_open();
    if (open == s_door_open) return false;
    s_door_open = open;
    *is_open = open;
    return true;
}

/* ---------------------------------------------------------------- on-board buttons */

uint32_t buttons_poll(void)
{
#if FEATURE_ONBOARD_IO
    static uint32_t last_ms, stable = PF_SW1 | PF_SW2, candidate = PF_SW1 | PF_SW2;
    static uint8_t count;
    if (!every_ms(&last_ms, 10)) return 0;

    uint32_t raw = GPIO_BITS(GPIO_PORTF_BASE, PF_SW1 | PF_SW2);   /* pressed = 0 */
    if (raw != candidate) { candidate = raw; count = 0; return 0; }
    if (count < 3) { count++; return 0; }                          /* 30 ms stable */
    if (raw == stable) return 0;

    uint32_t pressed = stable & ~raw;                              /* 1 -> 0 transitions */
    stable = raw;
    uint32_t events = 0;
    if (pressed & PF_SW1) events |= BTN_SW1;
    if (pressed & PF_SW2) events |= BTN_SW2;
    return events;
#else
    return 0;
#endif
}

/* ---------------------------------------------------------------- PIR (extra) */

static bool s_motion;

bool pir_poll(bool *motion)
{
#if FEATURE_PIR
    static uint32_t last_ms;
    static uint8_t agree;
    if (!every_ms(&last_ms, 50)) return false;
    bool raw = GPIO_BITS(GPIO_PORTA_BASE, PA_PIR) != 0;
    if (raw == s_motion) { agree = 0; return false; }
    if (++agree < 2) return false;                                 /* 2 reads in a row */
    agree = 0;
    s_motion = raw;
    *motion = raw;
    return true;
#else
    (void)motion;
    return false;
#endif
}

bool pir_motion(void)
{
    return s_motion;
}

/* ---------------------------------------------------------------- LEDs and buzzer (extras) */

void leds_show(bool lamp, bool plug, bool alarm)
{
#if FEATURE_ONBOARD_IO
    uint32_t v = (alarm ? PF_RED : 0) | (lamp ? PF_BLUE : 0) | (plug ? PF_GREEN : 0);
    GPIO_BITS(GPIO_PORTF_BASE, PF_RED | PF_BLUE | PF_GREEN) = v;
#else
    (void)lamp; (void)plug; (void)alarm;
#endif
}

static uint32_t s_chirp_until;
static bool s_chirping;

void buzzer_chirp(uint32_t ms)
{
#if FEATURE_BUZZER
    s_chirp_until = millis() + ms;
    s_chirping = true;
#else
    (void)ms;
#endif
}

void buzzer_update(bool alarm, bool urgent)
{
#if FEATURE_BUZZER
    uint32_t now = millis();
    if (s_chirping && (int32_t)(now - s_chirp_until) >= 0) s_chirping = false;
    bool on = s_chirping
           || (urgent && ((now / 100u) & 1u))                 /* 5 Hz for gas */
           || (alarm && ((now / 250u) & 1u));                 /* 2 Hz for temperature */
    GPIO_BITS(GPIO_PORTA_BASE, PA_BUZZER) = on ? PA_BUZZER : 0;
#else
    (void)alarm;
    (void)urgent;
#endif
}

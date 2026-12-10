/*
 * config.h - every setting you may need to change on the bench.
 */
#ifndef CONFIG_H
#define CONFIG_H

#define FW_VERSION "1.0.0"

/* System clock: 16 MHz crystal -> PLL -> 80 MHz. */
#define SYSCLK_HZ 80000000u

/* ---------------------------------------------------------------- Bluetooth / USB serial */
#define BT_BAUD  9600u     /* HC-05 on UART1 (PB0 = U1Rx, PB1 = U1Tx), fixed by the spec */
#define USB_BAUD 115200u   /* UART0 (PA0/PA1) = the LaunchPad's USB virtual COM port */

/* ---------------------------------------------------------------- Relays (PA2 lamp, PA3 plug)
 * Most 5 V relay modules are "active LOW": IN pulled to GND switches the relay ON.
 *   RELAY_ACTIVE_LOW 1 -> pins are open-drain: ON = drive low, OFF = let go (module pulls IN up).
 *                         This is the only way a 3.3 V pin can switch a 5 V low-trigger module OFF.
 *   RELAY_ACTIVE_LOW 0 -> pins are push-pull: ON = 3.3 V high (for "high-level trigger" modules).
 * If a relay clicks ON when the app says OFF, flip this value.
 */
#define RELAY_ACTIVE_LOW 1

/* ---------------------------------------------------------------- Door switch (PA4)
 * PA4 has the internal pull-up on, the other switch wire goes to GND.
 * A reed switch closes when the magnet is next to it (door closed) -> PA4 reads 0.
 * If your switch reports the opposite, set this to 1.
 */
#define DOOR_CLOSED_LEVEL 0
#define DOOR_DEBOUNCE_MS  30

/* ---------------------------------------------------------------- LM35 (PE3 = AIN0)
 * T[0.1 degC] = Vout[mV], because the LM35 gives 10 mV per degC.
 * Vref is the LaunchPad's 3.3 V analog supply.
 */
#define ADC_VREF_MV          3300u
#define TEMP_SAMPLE_MS       100u   /* 10 samples per 1 s report, each 64x hardware-averaged */
#define TEMP_OFFSET_TENTHS   0      /* calibration: add this many 0.1 degC to every reading */
#define TEMP_LIMIT_DEFAULT   30     /* degC, used until the app sends LIMIT:n */
#define TEMP_LIMIT_MIN       (-999) /* the spec says "any whole number"; LIMIT:n outside */
#define TEMP_LIMIT_MAX       999    /* this range gets ERR:...                          */

/* ---------------------------------------------------------------- Extras (bonus hardware)
 * Safe to leave enabled with nothing connected: PA5 has a pull-down, PA6 idles low.
 */
#define FEATURE_PIR        1   /* HC-SR501 OUT -> PA5, sends MOTION:1 / MOTION:0 */
#define FEATURE_BUZZER     1   /* active buzzer module IN -> PA6, beeps while ALARM:1 */
#define BUZZER_DOOR_CHIME  1   /* short beep on every door change */
#define FEATURE_ONBOARD_IO 1   /* RGB LED shows state; SW1 toggles lamp, SW2 toggles plug */
#define FEATURE_EEPROM     1   /* remember the temperature limit across resets */
#define FEATURE_WATCHDOG   1   /* reset the board if the main loop ever hangs */

#endif

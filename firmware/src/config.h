/*
 * config.h - every setting you may need to change on the bench.
 */
#ifndef CONFIG_H
#define CONFIG_H

#define FW_VERSION "1.1.0"

/* System clock: 16 MHz crystal -> PLL -> 80 MHz. */
#define SYSCLK_HZ 80000000u

/* ---------------------------------------------------------------- Bluetooth / USB serial */
#define BT_BAUD  9600u     /* HC-05 on UART1 (PB0 = U1Rx, PB1 = U1Tx), fixed by the spec */
#define USB_BAUD 115200u   /* UART0 (PA0/PA1) = the LaunchPad's USB virtual COM port */

/* HM-10 (or any BLE-UART module: AT-09, MLT-BT05, JDY-08, HC-08...) on UART5.
 * iPhones can't use the HC-05 (Bluetooth Classic serial), so the iOS app talks to
 * this second module. Both links run side by side and see the same messages.
 *   HM-10 TXD -> PE4 (U5Rx), HM-10 RXD <- PE5 (U5Tx), VCC 5 V, GND.            */
#define FEATURE_BLE 1
#define BLE_BAUD    9600u   /* HM-10 factory default */

/* ---------------------------------------------------------------- Relays (PA2 lamp, PA3 plug)
 * Most 5 V relay modules are "active LOW": IN pulled to GND switches the relay ON.
 *   RELAY_ACTIVE_LOW 1 -> pins are open-drain: ON = drive low, OFF = let go (module pulls IN up).
 *                         This is the only way a 3.3 V pin can switch a 5 V low-trigger module OFF.
 *   RELAY_ACTIVE_LOW 0 -> pins are push-pull: ON = 3.3 V high (for "high-level trigger" modules).
 * If a relay clicks ON when the app says OFF, or never clicks at all, flip this value.
 */
#define RELAY_ACTIVE_LOW 0   /* our build: an NPN transistor drives each relay coil, so HIGH = on */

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
 * The lines the extras send (MOTION, LIGHT, GAS, GASALARM, LOCK, OLED, FW, and LAMP/PLUG
 * after a button press) go to the USB and BLE links always, and to the HC-05 link only
 * after it sends EXT:1, so a course test tool on the HC-05 sees only the spec messages.
 */
#define FEATURE_PIR        1   /* HC-SR501 OUT -> PA5, sends MOTION:1 / MOTION:0 (pull-down: safe unwired) */
#define FEATURE_BUZZER     1   /* active buzzer, through a 2N2222 -> PA6 high sounds it: 2 Hz while ALARM:1, fast for gas */
#define BUZZER_DOOR_CHIME  1   /* short beep on every door change */
#define FEATURE_ONBOARD_IO 1   /* RGB LED shows state; SW1 toggles lamp, SW2 toggles plug */
#define FEATURE_EEPROM     1   /* remember the temperature limit across resets */
#define FEATURE_WATCHDOG   1   /* reset the board if the main loop ever hangs */

/* SSD1306 / SH1106 128x64 I2C OLED: SCL -> PB2, SDA -> PB3, VCC 3.3 V (not 5 V: the module's
 * pull-ups would put 5 V on the bus). Found automatically at 0x3C or 0x3D; with no
 * display fitted the firmware simply skips it.                                          */
#define FEATURE_OLED       1
#define OLED_COLUMN_OFFSET 0   /* 0 for 0.96" SSD1306; 2 for 1.3" SH1106 modules */
#define I2C_SPEED_HZ       400000u

/* SG90 micro servo as a door latch: signal -> PB4 (M0PWM2), V+ 5 V supply, GND common.
 * LOCK:1 is refused (ERR) while the door is open. The board starts unlocked.            */
#define FEATURE_SERVO      1
#define SERVO_UNLOCKED_US  1000u   /* pulse width for the open position  (~0 deg)  */
#define SERVO_LOCKED_US    2200u   /* pulse width for the locked position (~90 deg on our SG90) */
#define SERVO_HOLD_MS      700u    /* stop pulsing after the move so the servo doesn't buzz */

/* Analog extras on ADC1. They are OFF by default because an unconnected analog pin
 * floats and would report random values (and could raise a false gas alarm).
 * Wire the sensor first, then set the flag to 1 and re-flash.                          */
#define FEATURE_LIGHT      1   /* LDR + 10k divider -> PE2 (AIN1): LIGHT:0..100 */
#define LIGHT_INVERT       1   /* 1 if your divider reads LOWER in brighter light */
#define FEATURE_GAS        1   /* MQ-2 module AO -> 10k/20k divider -> PE1 (AIN2): GAS:0..100 */
#define GAS_ALARM_ON_PCT   70  /* GASALARM:1 at or above this. A new MQ-2 reads 30-45 % in clean air */
#define GAS_ALARM_OFF_PCT  60  /* GASALARM:0 below this (hysteresis)   for its first day or two.    */
#define GAS_WARMUP_MS      60000u  /* the MQ-2 heater needs about a minute before readings mean anything */

#endif

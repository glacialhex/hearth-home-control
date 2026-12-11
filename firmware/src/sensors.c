/*
 * sensors.c - optional analog sensors on ADC1, sample sequencer 3.
 *
 *   PE2 / AIN1  light: LDR + 10k divider          (FEATURE_LIGHT)
 *   PE1 / AIN2  gas:   MQ-2 module AO via divider (FEATURE_GAS)
 *
 * ADC1 is separate from ADC0 (the LM35), so these never disturb the
 * temperature readings. One channel is converted every 100 ms, in turn, and
 * each value is smoothed (moving average over about 8 samples).
 */
#include "sensors.h"
#include "config.h"
#include "system.h"
#include "tm4c123_regs.h"

#if FEATURE_LIGHT || FEATURE_GAS

#define SS3 (1u << 3)
#define PE_GAS   (1u << 1)
#define PE_LIGHT (1u << 2)

static int32_t s_light16 = -1;     /* percent x 16 */
static int32_t s_gas16 = -1;
static bool s_gas_alarm;
static bool s_busy;
static uint32_t s_last;
static uint32_t s_boot;
static uint8_t s_channel;          /* AIN number being converted */

static void start(uint8_t ain)
{
    s_channel = ain;
    ADC1_ACTSS_R &= ~SS3;
    ADC1_SSMUX3_R = ain;
    ADC1_ACTSS_R |= SS3;
    ADC1_ISC_R = SS3;
    ADC1_PSSI_R = SS3;
    s_busy = true;
}

static void smooth(int32_t *avg16, uint32_t raw)
{
    int32_t pct16 = (int32_t)((raw * 1600u + 2047u) / 4095u);
    *avg16 = *avg16 < 0 ? pct16 : *avg16 + (pct16 - *avg16) / 8;
}

void sensors_init(void)
{
    SYSCTL_RCGCADC_R  |= 0x02u;
    SYSCTL_RCGCGPIO_R |= 0x10u;
    while (!(SYSCTL_PRGPIO_R & 0x10u)) { }
    while (!(SYSCTL_PRADC_R & 0x02u)) { }

    uint32_t pins = (FEATURE_LIGHT ? PE_LIGHT : 0u) | (FEATURE_GAS ? PE_GAS : 0u);
    GPIO_DIR(GPIO_PORTE_BASE)   &= ~pins;
    GPIO_AFSEL(GPIO_PORTE_BASE) |= pins;
    GPIO_DEN(GPIO_PORTE_BASE)   &= ~pins;
    GPIO_AMSEL(GPIO_PORTE_BASE) |= pins;

    ADC1_CC_R     = 0x1;            /* PIOSC */
    ADC1_PC_R     = 0x1;
    ADC1_ACTSS_R &= ~SS3;
    ADC1_EMUX_R  &= ~0xF000u;       /* software trigger */
    ADC1_SSCTL3_R = 0x6;            /* IE0 | END0 */
    ADC1_IM_R    &= ~SS3;
    ADC1_SAC_R    = 0x6;            /* 64x averaging */
    s_boot = s_last = millis();
}

void sensors_poll(void)
{
    if (s_busy) {
        if (!(ADC1_RIS_R & SS3)) return;
        uint32_t raw = ADC1_SSFIFO3_R & 0xFFFu;
        ADC1_ISC_R = SS3;
        s_busy = false;
        if (s_channel == 1) {
            smooth(&s_light16, LIGHT_INVERT ? 4095u - raw : raw);
        } else {
            smooth(&s_gas16, raw);
            int32_t gas = (s_gas16 + 8) / 16;
            bool warm = millis() - s_boot >= GAS_WARMUP_MS;
            if (!s_gas_alarm && warm && gas >= GAS_ALARM_ON_PCT) s_gas_alarm = true;
            else if (s_gas_alarm && gas < GAS_ALARM_OFF_PCT) s_gas_alarm = false;
        }
        return;
    }
    if (millis() - s_last < 100u) return;
    s_last = millis();
#if FEATURE_LIGHT && FEATURE_GAS
    start(s_channel == 1 ? 2 : 1);
#elif FEATURE_LIGHT
    start(1);
#else
    start(2);
#endif
}

int32_t sensors_light(void) { return FEATURE_LIGHT && s_light16 >= 0 ? (s_light16 + 8) / 16 : -1; }
int32_t sensors_gas(void)   { return FEATURE_GAS && s_gas16 >= 0 ? (s_gas16 + 8) / 16 : -1; }
bool sensors_gas_alarm(void) { return s_gas_alarm; }

#else

void sensors_init(void) { }
void sensors_poll(void) { }
int32_t sensors_light(void) { return -1; }
int32_t sensors_gas(void) { return -1; }
bool sensors_gas_alarm(void) { return false; }

#endif

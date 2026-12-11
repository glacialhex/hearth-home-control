/*
 * tm4c123_regs.h - the few TM4C123GH6PM registers this project uses.
 *
 * Addresses come from the TM4C123GH6PM datasheet (SPMS376E). Only what the
 * firmware touches is listed, so the project builds without TivaWare.
 * If your course uses TI's full "tm4c123gh6pm.h", the names below can be
 * swapped for it one-for-one.
 */
#ifndef TM4C123_REGS_H
#define TM4C123_REGS_H

#include <stdint.h>

#define REG32(addr) (*((volatile uint32_t *)(addr)))

/* ---------------------------------------------------------------- System control */
#define SYSCTL_BASE        0x400FE000u
#define SYSCTL_RIS_R       REG32(SYSCTL_BASE + 0x050)
#define SYSCTL_RESC_R      REG32(SYSCTL_BASE + 0x05C)
#define SYSCTL_RCC_R       REG32(SYSCTL_BASE + 0x060)
#define SYSCTL_RCC2_R      REG32(SYSCTL_BASE + 0x070)
#define SYSCTL_SREEPROM_R  REG32(SYSCTL_BASE + 0x558)
#define SYSCTL_RCGCWD_R    REG32(SYSCTL_BASE + 0x600)
#define SYSCTL_RCGCGPIO_R  REG32(SYSCTL_BASE + 0x608)
#define SYSCTL_RCGCUART_R  REG32(SYSCTL_BASE + 0x618)
#define SYSCTL_RCGCI2C_R   REG32(SYSCTL_BASE + 0x620)
#define SYSCTL_RCGCADC_R   REG32(SYSCTL_BASE + 0x638)
#define SYSCTL_RCGCPWM_R   REG32(SYSCTL_BASE + 0x640)
#define SYSCTL_RCGCEEPROM_R REG32(SYSCTL_BASE + 0x658)
#define SYSCTL_PRWD_R      REG32(SYSCTL_BASE + 0xA00)
#define SYSCTL_PRGPIO_R    REG32(SYSCTL_BASE + 0xA08)
#define SYSCTL_PRUART_R    REG32(SYSCTL_BASE + 0xA18)
#define SYSCTL_PRI2C_R     REG32(SYSCTL_BASE + 0xA20)
#define SYSCTL_PRADC_R     REG32(SYSCTL_BASE + 0xA38)
#define SYSCTL_PRPWM_R     REG32(SYSCTL_BASE + 0xA40)
#define SYSCTL_PREEPROM_R  REG32(SYSCTL_BASE + 0xA58)

#define SYSCTL_RIS_PLLLRIS    (1u << 6)
#define SYSCTL_RIS_MOSCPUPRIS (1u << 8)
#define SYSCTL_RESC_WDT0      (1u << 3)
#define SYSCTL_RCC_MOSCDIS    (1u << 0)
#define SYSCTL_RCC_XTAL_M     (0x1Fu << 6)
#define SYSCTL_RCC_XTAL_16MHZ (0x15u << 6)
#define SYSCTL_RCC_USEPWMDIV  (1u << 20)
#define SYSCTL_RCC_PWMDIV_M   (0x7u << 17)
#define SYSCTL_RCC_PWMDIV_64  (0x5u << 17)
#define SYSCTL_RCC2_USERCC2   (1u << 31)
#define SYSCTL_RCC2_DIV400    (1u << 30)
#define SYSCTL_RCC2_SYSDIV2_M (0x7Fu << 22)   /* SYSDIV2 + SYSDIV2LSB */
#define SYSCTL_RCC2_PWRDN2    (1u << 13)
#define SYSCTL_RCC2_BYPASS2   (1u << 11)
#define SYSCTL_RCC2_OSCSRC2_M (0x7u << 4)

/* ---------------------------------------------------------------- GPIO (APB) */
#define GPIO_PORTA_BASE 0x40004000u
#define GPIO_PORTB_BASE 0x40005000u
#define GPIO_PORTE_BASE 0x40024000u
#define GPIO_PORTF_BASE 0x40025000u

/* Masked data access: only the bits in 'mask' are read or written. */
#define GPIO_BITS(base, mask) REG32((base) + ((uint32_t)(mask) << 2))

#define GPIO_DIR(base)   REG32((base) + 0x400)
#define GPIO_IS(base)    REG32((base) + 0x404)
#define GPIO_IBE(base)   REG32((base) + 0x408)
#define GPIO_IEV(base)   REG32((base) + 0x40C)
#define GPIO_IM(base)    REG32((base) + 0x410)
#define GPIO_RIS(base)   REG32((base) + 0x414)
#define GPIO_MIS(base)   REG32((base) + 0x418)
#define GPIO_ICR(base)   REG32((base) + 0x41C)
#define GPIO_AFSEL(base) REG32((base) + 0x420)
#define GPIO_DR8R(base)  REG32((base) + 0x508)
#define GPIO_ODR(base)   REG32((base) + 0x50C)
#define GPIO_PUR(base)   REG32((base) + 0x510)
#define GPIO_PDR(base)   REG32((base) + 0x514)
#define GPIO_DEN(base)   REG32((base) + 0x51C)
#define GPIO_LOCK(base)  REG32((base) + 0x520)
#define GPIO_CR(base)    REG32((base) + 0x524)
#define GPIO_AMSEL(base) REG32((base) + 0x528)
#define GPIO_PCTL(base)  REG32((base) + 0x52C)

#define GPIO_LOCK_KEY 0x4C4F434Bu

/* ---------------------------------------------------------------- UART */
#define UART0_BASE 0x4000C000u
#define UART1_BASE 0x4000D000u
#define UART5_BASE 0x40011000u

#define UART_DR(base)   REG32((base) + 0x000)
#define UART_ECR(base)  REG32((base) + 0x004)
#define UART_FR(base)   REG32((base) + 0x018)
#define UART_IBRD(base) REG32((base) + 0x024)
#define UART_FBRD(base) REG32((base) + 0x028)
#define UART_LCRH(base) REG32((base) + 0x02C)
#define UART_CTL(base)  REG32((base) + 0x030)
#define UART_IFLS(base) REG32((base) + 0x034)
#define UART_IM(base)   REG32((base) + 0x038)
#define UART_MIS(base)  REG32((base) + 0x040)
#define UART_ICR(base)  REG32((base) + 0x044)
#define UART_CC(base)   REG32((base) + 0xFC8)

#define UART_FR_TXFF   (1u << 5)
#define UART_FR_RXFE   (1u << 4)
#define UART_LCRH_WLEN8 (0x3u << 5)
#define UART_LCRH_FEN  (1u << 4)
#define UART_CTL_UARTEN (1u << 0)
#define UART_CTL_TXE   (1u << 8)
#define UART_CTL_RXE   (1u << 9)
#define UART_INT_RX    (1u << 4)
#define UART_INT_TX    (1u << 5)
#define UART_INT_RT    (1u << 6)
#define UART_INT_ERR   (0xFu << 7)  /* FE, PE, BE, OE */

/* ---------------------------------------------------------------- ADC0 */
#define ADC0_BASE 0x40038000u
#define ADC0_ACTSS_R   REG32(ADC0_BASE + 0x000)
#define ADC0_RIS_R     REG32(ADC0_BASE + 0x004)
#define ADC0_IM_R      REG32(ADC0_BASE + 0x008)
#define ADC0_ISC_R     REG32(ADC0_BASE + 0x00C)
#define ADC0_EMUX_R    REG32(ADC0_BASE + 0x014)
#define ADC0_PSSI_R    REG32(ADC0_BASE + 0x028)
#define ADC0_SAC_R     REG32(ADC0_BASE + 0x030)
#define ADC0_SSMUX3_R  REG32(ADC0_BASE + 0x0A0)
#define ADC0_SSCTL3_R  REG32(ADC0_BASE + 0x0A4)
#define ADC0_SSFIFO3_R REG32(ADC0_BASE + 0x0A8)
#define ADC0_PC_R      REG32(ADC0_BASE + 0xFC4)
#define ADC0_CC_R      REG32(ADC0_BASE + 0xFC8)

/* ---------------------------------------------------------------- ADC1 (extra analog sensors) */
#define ADC1_BASE 0x40039000u
#define ADC1_ACTSS_R   REG32(ADC1_BASE + 0x000)
#define ADC1_RIS_R     REG32(ADC1_BASE + 0x004)
#define ADC1_IM_R      REG32(ADC1_BASE + 0x008)
#define ADC1_ISC_R     REG32(ADC1_BASE + 0x00C)
#define ADC1_EMUX_R    REG32(ADC1_BASE + 0x014)
#define ADC1_PSSI_R    REG32(ADC1_BASE + 0x028)
#define ADC1_SAC_R     REG32(ADC1_BASE + 0x030)
#define ADC1_SSMUX3_R  REG32(ADC1_BASE + 0x0A0)
#define ADC1_SSCTL3_R  REG32(ADC1_BASE + 0x0A4)
#define ADC1_SSFIFO3_R REG32(ADC1_BASE + 0x0A8)
#define ADC1_PC_R      REG32(ADC1_BASE + 0xFC4)
#define ADC1_CC_R      REG32(ADC1_BASE + 0xFC8)

/* ---------------------------------------------------------------- I2C0 master (PB2 SCL, PB3 SDA) */
#define I2C0_BASE 0x40020000u
#define I2C0_MSA_R  REG32(I2C0_BASE + 0x000)
#define I2C0_MCS_R  REG32(I2C0_BASE + 0x004)
#define I2C0_MDR_R  REG32(I2C0_BASE + 0x008)
#define I2C0_MTPR_R REG32(I2C0_BASE + 0x00C)
#define I2C0_MIMR_R REG32(I2C0_BASE + 0x010)
#define I2C0_MRIS_R REG32(I2C0_BASE + 0x014)
#define I2C0_MICR_R REG32(I2C0_BASE + 0x01C)
#define I2C0_MCR_R  REG32(I2C0_BASE + 0x020)
#define I2C_MCS_RUN    (1u << 0)   /* write */
#define I2C_MCS_START  (1u << 1)
#define I2C_MCS_STOP   (1u << 2)
#define I2C_MCS_BUSY   (1u << 0)   /* read */
#define I2C_MCS_ERROR  (1u << 1)
#define I2C_MCS_ARBLST (1u << 4)
#define I2C_MCR_MFE    (1u << 4)

/* ---------------------------------------------------------------- PWM0, generator 1 (PB4 = M0PWM2) */
#define PWM0_BASE 0x40028000u
#define PWM0_ENABLE_R  REG32(PWM0_BASE + 0x008)
#define PWM0_1_CTL_R   REG32(PWM0_BASE + 0x080)
#define PWM0_1_LOAD_R  REG32(PWM0_BASE + 0x090)
#define PWM0_1_CMPA_R  REG32(PWM0_BASE + 0x098)
#define PWM0_1_GENA_R  REG32(PWM0_BASE + 0x0A0)

/* ---------------------------------------------------------------- EEPROM */
#define EEPROM_BASE 0x400AF000u
#define EEPROM_EEBLOCK_R  REG32(EEPROM_BASE + 0x004)
#define EEPROM_EEOFFSET_R REG32(EEPROM_BASE + 0x008)
#define EEPROM_EERDWR_R   REG32(EEPROM_BASE + 0x010)
#define EEPROM_EEDONE_R   REG32(EEPROM_BASE + 0x018)
#define EEPROM_EESUPP_R   REG32(EEPROM_BASE + 0x01C)
#define EEPROM_EEDONE_WORKING (1u << 0)
#define EEPROM_EESUPP_ERR     ((1u << 3) | (1u << 2))  /* PRETRY | ERETRY */

/* ---------------------------------------------------------------- Watchdog 0 */
#define WDT0_BASE 0x40000000u
#define WDT0_LOAD_R REG32(WDT0_BASE + 0x000)
#define WDT0_CTL_R  REG32(WDT0_BASE + 0x008)
#define WDT0_ICR_R  REG32(WDT0_BASE + 0x00C)
#define WDT0_TEST_R REG32(WDT0_BASE + 0x418)
#define WDT0_LOCK_R REG32(WDT0_BASE + 0xC00)
#define WDT_CTL_INTEN (1u << 0)
#define WDT_CTL_RESEN (1u << 1)
#define WDT_TEST_STALL (1u << 8)
#define WDT_UNLOCK_KEY 0x1ACCE551u

/* ---------------------------------------------------------------- Core (SysTick, NVIC) */
#define NVIC_ST_CTRL_R    REG32(0xE000E010u)
#define NVIC_ST_RELOAD_R  REG32(0xE000E014u)
#define NVIC_ST_CURRENT_R REG32(0xE000E018u)
#define NVIC_EN0_R        REG32(0xE000E100u)   /* IRQ 0-31; EN1 at +4 for 32-63 */

/* Interrupt numbers (vector index minus 16) */
#define IRQ_GPIOA 0
#define IRQ_UART0 5
#define IRQ_UART1 6
#define IRQ_GPIOF 30
#define IRQ_UART5 61   /* datasheet table 2-9; lives in NVIC_EN1 */

static inline void nvic_enable(unsigned irq)
{
    REG32(0xE000E100u + 4u * (irq >> 5)) = 1u << (irq & 31u);
}

static inline uint32_t irq_save(void)
{
    uint32_t primask;
    __asm volatile ("mrs %0, primask\n\tcpsid i" : "=r"(primask) :: "memory");
    return primask;
}

static inline void irq_restore(uint32_t primask)
{
    __asm volatile ("msr primask, %0" :: "r"(primask) : "memory");
}

static inline void irq_enable_all(void) { __asm volatile ("cpsie i" ::: "memory"); }

#endif

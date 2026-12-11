/*
 * uart.c - interrupt-driven UART0 (USB), UART1 (HC-05) and UART5 (HM-10 BLE), 8N1.
 *
 * Received bytes go from the RX FIFO into a ring buffer inside the ISR.
 * Sent bytes go into a TX ring buffer; the ISR moves them into the
 * hardware FIFO, so the main loop never waits for a slow 9600 baud line.
 */
#include "uart.h"
#include "config.h"
#include "tm4c123_regs.h"

#include <stdint.h>

#define RX_SIZE 128u   /* powers of two */
#define TX_SIZE 512u

typedef struct {
    uint32_t base;
    volatile uint8_t rx[RX_SIZE];
    volatile uint32_t rx_head, rx_tail;
    volatile uint8_t tx[TX_SIZE];
    volatile uint32_t tx_head, tx_tail;
} uart_port_t;

static uart_port_t s_port[PORT_COUNT];

static void uart_hw_init(uint32_t base, uint32_t baud)
{
    /* divisor * 64, rounded: SYSCLK / (16 * baud) * 64 = SYSCLK * 4 / baud */
    uint32_t div64 = (SYSCLK_HZ * 8u / baud + 1u) / 2u;

    UART_CTL(base)  = 0;
    UART_IBRD(base) = div64 >> 6;
    UART_FBRD(base) = div64 & 0x3Fu;
    UART_LCRH(base) = UART_LCRH_WLEN8 | UART_LCRH_FEN;   /* writing LCRH latches the divisor */
    UART_CC(base)   = 0;                                 /* clock = system clock */
    UART_IFLS(base) = 0;                                 /* RX int at 1/8 full, TX at 1/8 empty */
    UART_ICR(base)  = 0x7FFu;
    UART_IM(base)   = UART_INT_RX | UART_INT_RT;
    UART_CTL(base)  = UART_CTL_UARTEN | UART_CTL_TXE | UART_CTL_RXE;
}

void uart_init_all(void)
{
    SYSCTL_RCGCUART_R |= 0x23u;                          /* UART0, UART1, UART5 */
    SYSCTL_RCGCGPIO_R |= 0x13u;                          /* ports A, B, E */
    while ((SYSCTL_PRUART_R & 0x23u) != 0x23u) { }
    while ((SYSCTL_PRGPIO_R & 0x13u) != 0x13u) { }

    /* PA0 = U0Rx, PA1 = U0Tx */
    GPIO_AMSEL(GPIO_PORTA_BASE) &= ~0x03u;
    GPIO_AFSEL(GPIO_PORTA_BASE) |= 0x03u;
    GPIO_PCTL(GPIO_PORTA_BASE)   = (GPIO_PCTL(GPIO_PORTA_BASE) & ~0xFFu) | 0x11u;
    GPIO_DEN(GPIO_PORTA_BASE)   |= 0x03u;

    /* PB0 = U1Rx, PB1 = U1Tx (PB0/PB1 are 3.3 V only: the HC-05 TXD is 3.3 V logic).
     * The pull-up holds RX idle when no module is fitted, so noise can't fake commands. */
    GPIO_AMSEL(GPIO_PORTB_BASE) &= ~0x03u;
    GPIO_AFSEL(GPIO_PORTB_BASE) |= 0x03u;
    GPIO_PCTL(GPIO_PORTB_BASE)   = (GPIO_PCTL(GPIO_PORTB_BASE) & ~0xFFu) | 0x11u;
    GPIO_PUR(GPIO_PORTB_BASE)   |= 0x01u;
    GPIO_DEN(GPIO_PORTB_BASE)   |= 0x03u;

    s_port[PORT_USB].base = UART0_BASE;
    s_port[PORT_BT].base  = UART1_BASE;
    uart_hw_init(UART0_BASE, USB_BAUD);
    uart_hw_init(UART1_BASE, BT_BAUD);
    nvic_enable(IRQ_UART0);
    nvic_enable(IRQ_UART1);

#if FEATURE_BLE
    /* PE4 = U5Rx, PE5 = U5Tx (PCTL 1). PE4/PE5 double as AIN9/AIN8, so analog is switched off. */
    GPIO_AMSEL(GPIO_PORTE_BASE) &= ~0x30u;
    GPIO_AFSEL(GPIO_PORTE_BASE) |= 0x30u;
    GPIO_PCTL(GPIO_PORTE_BASE)   = (GPIO_PCTL(GPIO_PORTE_BASE) & ~0x00FF0000u) | 0x00110000u;
    GPIO_PUR(GPIO_PORTE_BASE)   |= 0x10u;
    GPIO_DEN(GPIO_PORTE_BASE)   |= 0x30u;

    s_port[PORT_BLE].base = UART5_BASE;
    uart_hw_init(UART5_BASE, BLE_BAUD);
    nvic_enable(IRQ_UART5);
#endif
}

/* Move bytes from the TX ring into the hardware FIFO. Interrupts must be off. */
static void tx_fill(uart_port_t *u)
{
    while (u->tx_tail != u->tx_head && !(UART_FR(u->base) & UART_FR_TXFF)) {
        UART_DR(u->base) = u->tx[u->tx_tail];
        u->tx_tail = (u->tx_tail + 1u) & (TX_SIZE - 1u);
    }
    if (u->tx_tail == u->tx_head) {
        UART_IM(u->base) &= ~UART_INT_TX;
    } else {
        UART_IM(u->base) |= UART_INT_TX;   /* FIFO full: finish from the TX interrupt */
    }
}

static void uart_isr(uart_port_t *u)
{
    uint32_t mis = UART_MIS(u->base);
    UART_ICR(u->base) = mis;

    while (!(UART_FR(u->base) & UART_FR_RXFE)) {
        uint32_t d = UART_DR(u->base);
        if (d & 0xF00u) {                  /* framing/parity/break/overrun: drop byte */
            UART_ECR(u->base) = 0;
            continue;
        }
        uint32_t next = (u->rx_head + 1u) & (RX_SIZE - 1u);
        if (next != u->rx_tail) {          /* drop when full */
            u->rx[u->rx_head] = (uint8_t)d;
            u->rx_head = next;
        }
    }

    if (mis & UART_INT_TX) tx_fill(u);
}

void UART0_Handler(void) { uart_isr(&s_port[PORT_USB]); }
void UART1_Handler(void) { uart_isr(&s_port[PORT_BT]); }
void UART5_Handler(void) { uart_isr(&s_port[PORT_BLE]); }

int uart_getc(port_t p)
{
    uart_port_t *u = &s_port[p];
    if (u->base == 0) return -1;           /* port not enabled in config.h */
    if (u->rx_tail == u->rx_head) return -1;
    int c = u->rx[u->rx_tail];
    u->rx_tail = (u->rx_tail + 1u) & (RX_SIZE - 1u);
    return c;
}

void uart_write(port_t p, const char *s)
{
    uart_port_t *u = &s_port[p];
    if (u->base == 0) return;
    while (*s) {
        uint32_t next = (u->tx_head + 1u) & (TX_SIZE - 1u);
        while (next == u->tx_tail) {       /* ring full: let the ISR drain it */
            uint32_t m = irq_save();
            tx_fill(u);
            irq_restore(m);
        }
        u->tx[u->tx_head] = (uint8_t)*s++;
        u->tx_head = next;
    }
    uint32_t m = irq_save();
    tx_fill(u);
    irq_restore(m);
}

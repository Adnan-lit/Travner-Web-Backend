package org.adnan.travner.dto;

/**
 * A payment method offered at checkout.
 *
 * @param method        CASH_ON_DELIVERY, BKASH, ROCKET or NAGAD
 * @param label         display name
 * @param accountNumber the shop's receiving number for wallets; null for cash on delivery
 * @param accountType   PERSONAL ("Send Money") or MERCHANT ("Payment"); null for cash on delivery
 */
public record PaymentMethodDTO(String method, String label, String accountNumber, String accountType) {
}

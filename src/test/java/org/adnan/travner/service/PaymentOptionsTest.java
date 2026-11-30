package org.adnan.travner.service;

import org.adnan.travner.dto.PaymentMethodDTO;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentOptionsTest {

    @Test
    void onlyWalletsWithAValidNumberAreOffered() {
        PaymentOptions options = new PaymentOptions(true,
                "+880 1712-345678", "merchant",
                "not a number", "PERSONAL",
                "", "PERSONAL");

        assertThat(options.available()).extracting(PaymentMethodDTO::method)
                .containsExactly("CASH_ON_DELIVERY", "BKASH");
        assertThat(options.available().get(1).accountNumber()).isEqualTo("01712345678");
        assertThat(options.available().get(1).accountType()).isEqualTo("MERCHANT");
        assertThat(options.enabled("rocket")).isEmpty();
        assertThat(options.enabled("bkash")).contains(PaymentOptions.Method.BKASH);
    }

    @Test
    void cashOnDeliveryCanBeSwitchedOff() {
        PaymentOptions options = new PaymentOptions(false, "", "PERSONAL", "", "PERSONAL", "01912345678", "PERSONAL");

        assertThat(options.enabled("CASH_ON_DELIVERY")).isEmpty();
        assertThat(options.available()).extracting(PaymentMethodDTO::method).containsExactly("NAGAD");
    }

    @Test
    void normalizesBangladeshiMobileNumbersAndTransactionIds() {
        assertThat(PaymentOptions.normalizeMobile("01712345678")).isEqualTo("01712345678");
        assertThat(PaymentOptions.normalizeMobile("8801712345678")).isEqualTo("01712345678");
        assertThat(PaymentOptions.normalizeMobile("01212345678")).isNull();
        assertThat(PaymentOptions.normalizeMobile("0171234567")).isNull();
        assertThat(PaymentOptions.normalizeTransactionId(" 8n7a6d5q4w ")).isEqualTo("8N7A6D5Q4W");
        assertThat(PaymentOptions.normalizeTransactionId("abc")).isNull();
        assertThat(PaymentOptions.normalizeTransactionId("8N7A-6D5Q")).isNull();
    }
}

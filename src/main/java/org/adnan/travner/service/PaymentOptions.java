package org.adnan.travner.service;

import lombok.extern.slf4j.Slf4j;
import org.adnan.travner.dto.PaymentMethodDTO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Payment methods the marketplace accepts. There is no gateway: buyers either pay cash on delivery
 * or send money from a mobile wallet (bKash, Rocket, Nagad) to the shop's number and submit the
 * transaction ID, which an admin then checks in the wallet app before confirming the order.
 *
 * <p>A wallet appears at checkout only when its receiving number is configured.
 */
@Component
@Slf4j
public class PaymentOptions {

    /** Bangladeshi mobile number: 11 digits starting 013-019. */
    public static final Pattern BD_MOBILE = Pattern.compile("^01[3-9]\\d{8}$");
    /** Wallet transaction IDs are short alphanumeric codes (bKash uses 10 characters). */
    public static final Pattern TRANSACTION_ID = Pattern.compile("^[A-Z0-9]{6,20}$");

    public enum Method {
        CASH_ON_DELIVERY("Cash on delivery", false),
        BKASH("bKash", true),
        ROCKET("Rocket", true),
        NAGAD("Nagad", true);

        private final String label;
        private final boolean wallet;

        Method(String label, boolean wallet) {
            this.label = label;
            this.wallet = wallet;
        }

        public String label() {
            return label;
        }

        /** Paid up front by a manual transfer that an admin must verify. */
        public boolean isWallet() {
            return wallet;
        }
    }

    /** Personal accounts receive "Send Money"; merchant accounts receive "Payment". */
    public enum AccountType { PERSONAL, MERCHANT }

    private record WalletAccount(String number, AccountType type) {
    }

    private final boolean cashOnDeliveryEnabled;
    private final Map<Method, WalletAccount> wallets = new EnumMap<>(Method.class);

    public PaymentOptions(
            @Value("${app.payment.cod-enabled:true}") boolean cashOnDeliveryEnabled,
            @Value("${app.payment.bkash.number:}") String bkashNumber,
            @Value("${app.payment.bkash.account-type:PERSONAL}") String bkashType,
            @Value("${app.payment.rocket.number:}") String rocketNumber,
            @Value("${app.payment.rocket.account-type:PERSONAL}") String rocketType,
            @Value("${app.payment.nagad.number:}") String nagadNumber,
            @Value("${app.payment.nagad.account-type:PERSONAL}") String nagadType) {
        this.cashOnDeliveryEnabled = cashOnDeliveryEnabled;
        register(Method.BKASH, bkashNumber, bkashType);
        register(Method.ROCKET, rocketNumber, rocketType);
        register(Method.NAGAD, nagadNumber, nagadType);
    }

    private void register(Method method, String rawNumber, String rawType) {
        String number = normalizeMobile(rawNumber);
        if (number == null) {
            if (rawNumber != null && !rawNumber.isBlank()) {
                // Never accept payments to a number we cannot read back to the buyer correctly.
                log.warn("{} receiving number is not a valid Bangladeshi mobile number; {} is disabled",
                        method.label(), method.label());
            }
            return;
        }
        AccountType type;
        try {
            type = AccountType.valueOf(rawType == null ? "PERSONAL" : rawType.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            log.warn("Unknown {} account type '{}'; using PERSONAL", method.label(), rawType);
            type = AccountType.PERSONAL;
        }
        wallets.put(method, new WalletAccount(number, type));
    }

    /** Methods buyers can choose right now, cash on delivery first. */
    public List<PaymentMethodDTO> available() {
        List<PaymentMethodDTO> methods = new ArrayList<>();
        if (cashOnDeliveryEnabled) {
            methods.add(new PaymentMethodDTO(Method.CASH_ON_DELIVERY.name(), Method.CASH_ON_DELIVERY.label(),
                    null, null));
        }
        wallets.forEach((method, account) -> methods.add(new PaymentMethodDTO(
                method.name(), method.label(), account.number(), account.type().name())));
        return methods;
    }

    /** The enabled method with this name, if any. */
    public Optional<Method> enabled(String name) {
        if (name == null) {
            return Optional.empty();
        }
        Method method;
        try {
            method = Method.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        boolean on = method == Method.CASH_ON_DELIVERY ? cashOnDeliveryEnabled : wallets.containsKey(method);
        return on ? Optional.of(method) : Optional.empty();
    }

    /** The shop's receiving number for a wallet method, or null for cash on delivery. */
    public String accountNumber(Method method) {
        WalletAccount account = wallets.get(method);
        return account == null ? null : account.number();
    }

    /** Accepts 01XXXXXXXXX, +8801XXXXXXXXX or 8801XXXXXXXXX with spaces or dashes; returns 01XXXXXXXXX. */
    public static String normalizeMobile(String raw) {
        if (raw == null) {
            return null;
        }
        String digits = raw.replaceAll("[\\s-]", "");
        if (digits.startsWith("+")) {
            digits = digits.substring(1);
        }
        if (digits.startsWith("880")) {
            digits = digits.substring(2);
        }
        return BD_MOBILE.matcher(digits).matches() ? digits : null;
    }

    /** Upper-cases and trims a transaction ID; returns null when it is not a plausible ID. */
    public static String normalizeTransactionId(String raw) {
        if (raw == null) {
            return null;
        }
        String id = raw.trim().toUpperCase(Locale.ROOT);
        return TRANSACTION_ID.matcher(id).matches() ? id : null;
    }
}

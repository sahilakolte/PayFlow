package com.payflow.payments.service;

import com.payflow.payments.api.ApiException;
import com.payflow.payments.api.Requests;
import org.springframework.stereotype.Component;

import java.time.YearMonth;
import java.util.Map;

/**
 * Fake card network. No real cards are charged, test numbers decide the result
 * (same idea as stripe's 4242 cards).
 */
@Component
public class CardNetwork {

    private static final Map<String, String> DECLINES = Map.of(
            "4000000000000002", "generic_decline",
            "4000000000009995", "insufficient_funds",
            "4000000000000069", "expired_card",
            "4000000000000127", "incorrect_cvc",
            "4000000000000119", "processing_error");

    public record Result(boolean approved, String declineCode, String brand, String last4) {
    }

    public Result authorize(Requests.Card card, long amount) {
        String number = card.number().replaceAll("[\\s-]", "");
        if (!number.matches("\\d{13,19}") || !luhnOk(number)) {
            throw new ApiException(org.springframework.http.HttpStatus.PAYMENT_REQUIRED, "card_error",
                    "invalid_number", "Your card number is incorrect");
        }
        String brand = brand(number);
        String last4 = number.substring(number.length() - 4);

        if (YearMonth.of(card.expYear(), card.expMonth()).isBefore(YearMonth.now())) {
            return new Result(false, "expired_card", brand, last4);
        }
        String decline = DECLINES.get(number);
        if (decline != null) {
            return new Result(false, decline, brand, last4);
        }
        return new Result(true, null, brand, last4);
    }

    static boolean luhnOk(String number) {
        int sum = 0;
        boolean dbl = false;
        for (int i = number.length() - 1; i >= 0; i--) {
            int d = number.charAt(i) - '0';
            if (dbl) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            dbl = !dbl;
        }
        return sum % 10 == 0;
    }

    static String brand(String number) {
        if (number.startsWith("4")) {
            return "visa";
        }
        if (number.matches("5[1-5].*")) {
            return "mastercard";
        }
        if (number.startsWith("34") || number.startsWith("37")) {
            return "amex";
        }
        return "unknown";
    }
}

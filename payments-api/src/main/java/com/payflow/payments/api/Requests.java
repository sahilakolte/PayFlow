package com.payflow.payments.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// request bodies for the public api
public final class Requests {

    private Requests() {
    }

    public record Card(
            @NotBlank String number,
            @NotNull @Min(1) @Max(12) Integer expMonth,
            @NotNull @Min(2000) Integer expYear,
            String cvc,
            @Pattern(regexp = "[A-Z]{2}") String country) {

        // never print the full card number anywhere
        @Override
        public String toString() {
            String n = number == null ? "" : number;
            String last4 = n.length() >= 4 ? n.substring(n.length() - 4) : "";
            return "Card[****" + last4 + "]";
        }
    }

    public record CreatePayment(
            @NotNull @Min(50) @Max(99_999_999) Long amount,
            @NotBlank @Pattern(regexp = "[a-z]{3}") String currency,
            @Pattern(regexp = "automatic|manual") String captureMethod,
            @Size(max = 500) String description,
            @Email String customerEmail,
            @Valid Card card,
            Boolean confirm) {
    }

    public record Confirm(@Valid Card card) {
    }

    public record Capture(@Min(1) Long amountToCapture) {
    }

    public record CreateRefund(@NotBlank String paymentIntent, @Min(1) Long amount, @Size(max = 100) String reason) {
    }
}

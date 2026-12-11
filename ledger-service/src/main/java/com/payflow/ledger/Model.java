package com.payflow.ledger;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;

public final class Model {

    private Model() {
    }

    public record EntryRequest(
            @NotBlank @Size(max = 120) String account,
            @NotBlank @Pattern(regexp = "debit|credit") String direction,
            @NotNull @Positive Long amount) {
    }

    public record TransactionRequest(
            @NotBlank @Size(max = 100) String reference,
            @NotBlank @Size(max = 30) String type,
            @NotBlank @Pattern(regexp = "[a-z]{3}") String currency,
            @Size(max = 500) String description,
            @NotEmpty @Size(min = 2) List<@Valid EntryRequest> entries) {
    }

    public record Entry(String account, String direction, long amount, String currency) {
    }

    public record Transaction(long id, String reference, String type, String currency, String description,
                              OffsetDateTime createdAt, List<Entry> entries) {
    }

    public record Money(String currency, long amount) {
    }
}

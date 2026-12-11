package com.payflow.payments.api;

public record ErrorBody(Error error) {

    public record Error(String type, String code, String message) {
    }

    public static ErrorBody of(String type, String code, String message) {
        return new ErrorBody(new Error(type, code, message));
    }
}

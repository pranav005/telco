package com.order_service.demo.exception;

public class MixedCurrencyException extends RuntimeException {

    public MixedCurrencyException(String message) {
        super(message);
    }
}

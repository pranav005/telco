package com.catalog_service.demo.exception;

public class InvalidProductTypeException extends RuntimeException {

    public InvalidProductTypeException(String message) {
        super(message);
    }
}

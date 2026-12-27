package com.order_service.demo.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.order_service.demo.exception.CatalogNotFoundException;
import com.order_service.demo.exception.CatalogUnavailableException;
import com.order_service.demo.exception.MixedCurrencyException;
import com.order_service.demo.exception.OrderNotFoundException;
import com.order_service.demo.exception.OrderStatusInvalidForCancellation;

@RestControllerAdvice(assignableTypes = {OrderController.class})
public class OrderExceptionHandler {


    // An unknown product id is a problem with the order request, not a missing resource.
    @ExceptionHandler(CatalogNotFoundException.class)
    public ResponseEntity<String> handleCatalogNotFoundException(CatalogNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(exception.getMessage());
    }

    @ExceptionHandler(MixedCurrencyException.class)
    public ResponseEntity<String> handleMixedCurrencyException(MixedCurrencyException exception) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(exception.getMessage());
    }

    @ExceptionHandler(CatalogUnavailableException.class)
    public ResponseEntity<String> handleCatalogUnavailableException(CatalogUnavailableException exception){
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(exception.getMessage());
    }

    @ExceptionHandler(OrderNotFoundException.class)
    public ResponseEntity<String> handleOrderNotFoundException(OrderNotFoundException exception){
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(exception.getMessage());
    }

    @ExceptionHandler(OrderStatusInvalidForCancellation.class)
    public ResponseEntity<String> handleOrderStatusInvalidForCancellation(OrderStatusInvalidForCancellation exception){
        return ResponseEntity.status(HttpStatus.CONFLICT).body(exception.getMessage());
    }
}

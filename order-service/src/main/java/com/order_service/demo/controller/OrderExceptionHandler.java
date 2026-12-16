package com.order_service.demo.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.order_service.demo.exception.CatalogNotFoundException;
import com.order_service.demo.exception.CatalogUnavailableException;
import com.order_service.demo.service.CatalogClient;

@RestControllerAdvice(assignableTypes = {CatalogClient.class})
public class OrderExceptionHandler {


    @ExceptionHandler(CatalogNotFoundException.class)
    public ResponseEntity<String> handleCatalogNotFoundException(CatalogNotFoundException exception) {
        return ResponseEntity.notFound().build();
    }

    @ExceptionHandler(CatalogUnavailableException.class)
    public ResponseEntity<String> handleCatalogUnavailableException(CatalogUnavailableException exception){
        return ResponseEntity.internalServerError().body(exception.getMessage());
    }
}

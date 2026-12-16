package com.catalog_service.demo.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.catalog_service.demo.exception.InvalidProductTypeException;
import com.catalog_service.demo.exception.ProductsNotFoundException;

@RestControllerAdvice(assignableTypes = ProductController.class)
public class ProductExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> handleValidation(MethodArgumentNotValidException exception) {
        Map<String, String> errors = new LinkedHashMap<>();
        for (var error : exception.getBindingResult().getFieldErrors()) {
            errors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        return ResponseEntity.badRequest().body(errors);
    }

    @ExceptionHandler(InvalidProductTypeException.class)
    public ResponseEntity<Map<String, String>> handleInvalidProductType1(InvalidProductTypeException exception) {
        return ResponseEntity.badRequest().body(Map.of("type", exception.getMessage()));
    }

    @ExceptionHandler(InvalidProductTypeException.class)
    public ResponseEntity<Map<String, String>> handleProductNotFoundException(ProductsNotFoundException exception) {
        return ResponseEntity.badRequest().body(Map.of("Products not found:", exception.getMessage()));
    }
}

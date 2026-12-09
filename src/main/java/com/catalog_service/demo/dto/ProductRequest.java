package com.catalog_service.demo.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

public record ProductRequest(
        @NotBlank(message = "Name is required") String name,
        @NotNull(message = "Price is required")
        @PositiveOrZero(message = "Price must be zero or greater") BigDecimal price,
        @NotBlank(message = "Type is required") String type,
        @NotBlank(message = "Currency is required") String currency,
        @NotBlank(message = "Status is required") String status,
        LocalDate created_at) {
}

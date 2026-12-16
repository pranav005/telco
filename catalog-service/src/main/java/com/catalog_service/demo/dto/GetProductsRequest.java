package com.catalog_service.demo.dto;

import java.util.List;

import jakarta.validation.constraints.NotEmpty;

public record GetProductsRequest(
    @NotEmpty(message = "ProductId is required") List<Long> products
) {

}

package com.catalog_service.demo.dto;

import java.util.List;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SearchProductsRequest(
    @NotEmpty(message = "List cannot be empty!")
    @Size(max = 100, message = "Max 100 productids allowed!")
    List<@NotNull Long> productIds
) {

}

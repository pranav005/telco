package com.order_service.demo.dto;

import java.math.BigDecimal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CatalogProduct(Long id, String name, BigDecimal price,
                             String currency, String productStatus) {

}

package com.catalog_service.demo.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ProductResponse(String name, BigDecimal price, String type, String currency, String status, LocalDate created_at) {

}

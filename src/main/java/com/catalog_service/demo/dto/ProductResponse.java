package com.catalog_service.demo.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

public record ProductResponse(long id ,String name, BigDecimal price, String type, String currency) {

}

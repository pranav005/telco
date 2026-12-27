package com.order_service.demo.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

public record OrderRequest(@NotBlank String customerId, @NotEmpty List<@Valid OrderItemRequest> items) {

}

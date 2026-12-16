package com.order_service.demo.dto;

import java.math.BigDecimal;
import java.util.List;

public record OrderResponse(Long orderId, BigDecimal total, OrderStatus status, String currency, List<OrderItemResponse> items) {

}

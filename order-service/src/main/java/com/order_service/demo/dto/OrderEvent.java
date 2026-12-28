package com.order_service.demo.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

// Payload of the OrderPlaced and OrderCancelled events published to Kafka.
public record OrderEvent(UUID eventId, String eventType, Instant occurredAt, Long orderId, String customerId,
        OrderStatus status, BigDecimal total, String currency, List<Item> items) {

    public record Item(Long productId, String productName, BigDecimal unitPrice, int quantity) {
    }
}

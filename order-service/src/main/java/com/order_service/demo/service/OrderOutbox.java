package com.order_service.demo.service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.order_service.demo.dto.OrderEvent;
import com.order_service.demo.models.Order;
import com.order_service.demo.models.OutboxEvent;
import com.order_service.demo.repo.OutboxEventRepository;

import tools.jackson.databind.json.JsonMapper;

// Records order events in the outbox table. Callers must already be in the
// transaction that changes the order, so the event commits or rolls back with it.
@Component
public class OrderOutbox {

    static final String AGGREGATE_TYPE = "Order";
    static final String ORDER_PLACED = "OrderPlaced";
    static final String ORDER_CANCELLED = "OrderCancelled";

    private final OutboxEventRepository outboxEventRepository;
    private final JsonMapper jsonMapper;

    public OrderOutbox(OutboxEventRepository outboxEventRepository, JsonMapper jsonMapper) {
        this.outboxEventRepository = outboxEventRepository;
        this.jsonMapper = jsonMapper;
    }

    public void orderPlaced(Order order) {
        record(ORDER_PLACED, order);
    }

    public void orderCancelled(Order order) {
        record(ORDER_CANCELLED, order);
    }

    private void record(String eventType, Order order) {
        Long orderId = Objects.requireNonNull(order.getId(), "order must be saved before its event is recorded");
        UUID eventId = UUID.randomUUID();
        Instant now = Instant.now();
        List<OrderEvent.Item> items = order.getOrderItems().stream()
                .map(item -> new OrderEvent.Item(item.getProductId(), item.getProductName(),
                        item.getUnitPrice(), item.getQuantity()))
                .toList();
        OrderEvent event = new OrderEvent(eventId, eventType, now, orderId, order.getCustomerId(),
                order.getStatus(), order.getTotal(), order.getCurrency(), items);
        outboxEventRepository.save(new OutboxEvent(eventId, AGGREGATE_TYPE, orderId.toString(), eventType,
                jsonMapper.writeValueAsString(event), now));
    }
}

package com.order_service.demo.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.order_service.demo.dto.OrderStatus;
import com.order_service.demo.models.Order;
import com.order_service.demo.models.OrderItem;
import com.order_service.demo.models.OutboxEvent;
import com.order_service.demo.repo.OutboxEventRepository;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@ExtendWith(MockitoExtension.class)
class OrderOutboxTest {

    @Mock
    OutboxEventRepository outboxEventRepository;

    JsonMapper jsonMapper = JsonMapper.builder().build();

    // Reads amounts as BigDecimal so the test sees the scale that was written ("9.00", not 9.0).
    JsonMapper reader = JsonMapper.builder().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

    OrderOutbox orderOutbox;

    @BeforeEach
    void createOutbox() {
        orderOutbox = new OrderOutbox(outboxEventRepository, jsonMapper);
    }

    private static Order savedOrder(long id, OrderStatus status) {
        LocalDate today = LocalDate.now();
        Order order = new Order("customer-1", status, BigDecimal.ZERO, "USD", null, today, today);
        order.addItem(new OrderItem(order, 7L, "SIM card", 2, new BigDecimal("4.50")));
        ReflectionTestUtils.setField(order, "id", id);
        return order;
    }

    private OutboxEvent savedEvent() {
        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void orderPlacedIsWrittenAsAnUnsentEventKeyedByTheOrder() {
        orderOutbox.orderPlaced(savedOrder(42L, OrderStatus.PLACED));

        OutboxEvent event = savedEvent();
        assertEquals("Order", event.getAggregateType());
        assertEquals("42", event.getAggregateId());
        assertEquals("OrderPlaced", event.getEventType());
        assertNotNull(event.getEventId());
        assertNotNull(event.getCreatedAt());
        assertFalse(event.isSent());
    }

    @Test
    void orderPlacedPayloadCarriesTheOrderDetails() {
        orderOutbox.orderPlaced(savedOrder(42L, OrderStatus.PLACED));

        OutboxEvent event = savedEvent();
        JsonNode payload = reader.readTree(event.getPayload());
        assertEquals(event.getEventId().toString(), payload.get("eventId").asString());
        assertEquals("OrderPlaced", payload.get("eventType").asString());
        assertEquals(42L, payload.get("orderId").asLong());
        assertEquals("customer-1", payload.get("customerId").asString());
        assertEquals("PLACED", payload.get("status").asString());
        assertEquals(new BigDecimal("9.00"), payload.get("total").decimalValue());
        assertEquals("USD", payload.get("currency").asString());
        assertEquals(7L, payload.get("items").get(0).get("productId").asLong());
        assertEquals(2, payload.get("items").get(0).get("quantity").asInt());
        assertNotNull(payload.get("occurredAt").asString());
    }

    @Test
    void orderCancelledIsWrittenWithTheCancelledStatus() {
        orderOutbox.orderCancelled(savedOrder(42L, OrderStatus.CANCELLED));

        OutboxEvent event = savedEvent();
        assertEquals("OrderCancelled", event.getEventType());
        assertEquals("42", event.getAggregateId());
        assertEquals("CANCELLED", reader.readTree(event.getPayload()).get("status").asString());
    }
}

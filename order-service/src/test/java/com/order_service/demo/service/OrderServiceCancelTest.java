package com.order_service.demo.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.order_service.demo.dto.OrderResponse;
import com.order_service.demo.dto.OrderStatus;
import com.order_service.demo.exception.OrderStatusInvalidForCancellation;
import com.order_service.demo.models.Order;
import com.order_service.demo.repo.OrderRepository;

@ExtendWith(MockitoExtension.class)
class OrderServiceCancelTest {

    @Mock
    OrderRepository orderRepository;

    @Mock
    CatalogClient catalogClient;

    @Mock
    OrderOutbox orderOutbox;

    @InjectMocks
    OrderService orderService;

    private Order orderWithStatus(OrderStatus status) {
        LocalDate today = LocalDate.now();
        return new Order("customer-1", status, BigDecimal.ZERO, "INR", null, today, today);
    }

    @Test
    void placedOrderCanBeCancelled() {
        Order order = orderWithStatus(OrderStatus.PLACED);
        when(orderRepository.findForUpdateById(1L)).thenReturn(Optional.of(order));

        OrderResponse response = orderService.cancelOrder(1L);

        assertEquals(OrderStatus.CANCELLED, response.status());
        verify(orderRepository).save(order);
        verify(orderOutbox).orderCancelled(order);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = { "CONFIRMED", "CANCELLED" })
    void nonPlacedOrderCannotBeCancelled(OrderStatus status) {
        when(orderRepository.findForUpdateById(1L)).thenReturn(Optional.of(orderWithStatus(status)));

        assertThrows(OrderStatusInvalidForCancellation.class, () -> orderService.cancelOrder(1L));
        verify(orderRepository, never()).save(any());
        verifyNoInteractions(orderOutbox);
    }
}

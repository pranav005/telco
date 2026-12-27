package com.order_service.demo.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Spy;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionOperations;

import com.order_service.demo.dto.CatalogProduct;
import com.order_service.demo.dto.OrderItemRequest;
import com.order_service.demo.dto.OrderRequest;
import com.order_service.demo.dto.OrderResponse;
import com.order_service.demo.dto.OrderStatus;
import com.order_service.demo.exception.CatalogNotFoundException;
import com.order_service.demo.exception.MixedCurrencyException;
import com.order_service.demo.models.Order;
import com.order_service.demo.repo.OrderRepository;

@ExtendWith(MockitoExtension.class)
class OrderServiceCreateTest {

    @Mock
    OrderRepository orderRepository;

    @Mock
    CatalogClient catalogClient;

    @Mock
    OrderOutbox orderOutbox;

    // Runs the transaction callback inline; real commit and rollback are covered by
    // OrderServiceTransactionTest and OrderOutboxIntegrationTest.
    @Spy
    TransactionOperations transactionOperations = TransactionOperations.withoutTransaction();

    @InjectMocks
    OrderService orderService;

    private static CatalogProduct product(long id, String price, String currency) {
        return new CatalogProduct(id, "product-" + id, new BigDecimal(price), currency, "ACTIVE");
    }

    private static OrderRequest orderFor(long... productIds) {
        List<OrderItemRequest> items = java.util.Arrays.stream(productIds)
                .mapToObj(id -> new OrderItemRequest(id, 2)).toList();
        return new OrderRequest("customer-1", items);
    }

    @Test
    void orderTakesItsCurrencyFromTheProducts() {
        when(catalogClient.getCatalogProduct(List.of(1L, 2L)))
                .thenReturn(List.of(product(1, "10.00", "USD"), product(2, "5.00", "USD")));
        when(orderRepository.save(any(Order.class))).thenAnswer(call -> call.getArgument(0));

        OrderResponse response = orderService.createOrder(orderFor(1, 2));

        assertEquals("USD", response.currency());
        assertEquals(new BigDecimal("30.00"), response.total());
        assertEquals(2, response.items().size());
    }

    @Test
    void placedOrderWritesAnOrderPlacedEventForTheSavedOrder() {
        Order saved = new Order("customer-1", OrderStatus.PLACED, BigDecimal.ZERO, "USD", null, null, null);
        when(catalogClient.getCatalogProduct(List.of(1L)))
                .thenReturn(List.of(product(1, "10.00", "USD")));
        when(orderRepository.save(any(Order.class))).thenReturn(saved);

        orderService.createOrder(orderFor(1));

        verify(orderOutbox).orderPlaced(saved);
    }

    @Test
    void unknownProductIsRejectedWithoutWritingAnEvent() {
        when(catalogClient.getCatalogProduct(List.of(1L, 2L)))
                .thenReturn(List.of(product(1, "10.00", "USD")));

        assertThrows(CatalogNotFoundException.class, () -> orderService.createOrder(orderFor(1, 2)));
        verify(orderRepository, never()).save(any());
        verifyNoInteractions(orderOutbox);
    }

    @Test
    void productsInDifferentCurrenciesAreRejected() {
        when(catalogClient.getCatalogProduct(List.of(1L, 2L)))
                .thenReturn(List.of(product(1, "10.00", "USD"), product(2, "5.00", "INR")));

        assertThrows(MixedCurrencyException.class, () -> orderService.createOrder(orderFor(1, 2)));
        verify(orderRepository, never()).save(any());
        verifyNoInteractions(orderOutbox);
    }

    @Test
    void productWithoutACurrencyIsRejected() {
        when(catalogClient.getCatalogProduct(List.of(1L)))
                .thenReturn(List.of(product(1, "10.00", null)));

        assertThrows(MixedCurrencyException.class, () -> orderService.createOrder(orderFor(1)));
        verify(orderRepository, never()).save(any());
        verifyNoInteractions(orderOutbox);
    }
}

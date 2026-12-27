package com.order_service.demo.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.order_service.demo.dto.CatalogProduct;
import com.order_service.demo.dto.OrderItemRequest;
import com.order_service.demo.dto.OrderRequest;
import com.order_service.demo.dto.OrderResponse;
import com.order_service.demo.exception.MixedCurrencyException;
import com.order_service.demo.models.Order;
import com.order_service.demo.repo.OrderRepository;

@ExtendWith(MockitoExtension.class)
class OrderServiceCreateTest {

    @Mock
    OrderRepository orderRepository;

    @Mock
    CatalogClient catalogClient;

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
    void productsInDifferentCurrenciesAreRejected() {
        when(catalogClient.getCatalogProduct(List.of(1L, 2L)))
                .thenReturn(List.of(product(1, "10.00", "USD"), product(2, "5.00", "INR")));

        assertThrows(MixedCurrencyException.class, () -> orderService.createOrder(orderFor(1, 2)));
        verify(orderRepository, never()).save(any());
    }

    @Test
    void productWithoutACurrencyIsRejected() {
        when(catalogClient.getCatalogProduct(List.of(1L)))
                .thenReturn(List.of(product(1, "10.00", null)));

        assertThrows(MixedCurrencyException.class, () -> orderService.createOrder(orderFor(1)));
        verify(orderRepository, never()).save(any());
    }
}

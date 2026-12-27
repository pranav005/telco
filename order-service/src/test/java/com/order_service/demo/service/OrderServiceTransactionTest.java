package com.order_service.demo.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import com.order_service.demo.dto.CatalogProduct;
import com.order_service.demo.dto.OrderItemRequest;
import com.order_service.demo.dto.OrderRequest;
import com.order_service.demo.dto.OrderStatus;
import com.order_service.demo.exception.MixedCurrencyException;
import com.order_service.demo.exception.OrderStatusInvalidForCancellation;
import com.order_service.demo.models.Order;
import com.order_service.demo.repo.OrderRepository;

// The outbox event is written in the same transaction as the order change, so creating
// and cancelling must each run inside one: commit on success, roll back on failure,
// and a failed event write must undo the order change with it.
@SpringJUnitConfig(OrderServiceTransactionTest.Config.class)
class OrderServiceTransactionTest {

    @Configuration
    @EnableTransactionManagement
    static class Config {
        @Bean
        OrderService orderService() {
            return new OrderService();
        }

        @Bean
        TransactionTemplate transactionTemplate(PlatformTransactionManager transactionManager) {
            return new TransactionTemplate(transactionManager);
        }
    }

    @Autowired
    OrderService orderService;

    @MockitoBean
    OrderRepository orderRepository;

    @MockitoBean
    CatalogClient catalogClient;

    @MockitoBean
    OrderOutbox orderOutbox;

    @MockitoBean
    PlatformTransactionManager transactionManager;

    TransactionStatus transaction = mock(TransactionStatus.class);

    @BeforeEach
    void openTransactionsOnTheMockManager() {
        when(transactionManager.getTransaction(any())).thenReturn(transaction);
    }

    private static Order orderWithStatus(OrderStatus status) {
        LocalDate today = LocalDate.now();
        return new Order("customer-1", status, BigDecimal.ZERO, "INR", null, today, today);
    }

    private static OrderRequest orderForProduct(long productId) {
        return new OrderRequest("customer-1", List.of(new OrderItemRequest(productId, 1)));
    }

    private static CatalogProduct product(long id, String currency) {
        return new CatalogProduct(id, "product-" + id, new BigDecimal("10.00"), currency, "ACTIVE");
    }

    @Test
    void successfulCreationCommitsItsTransaction() {
        when(catalogClient.getCatalogProduct(List.of(1L))).thenReturn(List.of(product(1, "USD")));
        when(orderRepository.save(any(Order.class))).thenAnswer(call -> call.getArgument(0));

        orderService.createOrder(orderForProduct(1));

        verify(transactionManager).commit(transaction);
        verify(transactionManager, never()).rollback(any());
    }

    // Validation runs before the transaction, so a rejected order never takes a connection.
    @Test
    void rejectedCreationNeverOpensATransaction() {
        when(catalogClient.getCatalogProduct(List.of(1L))).thenReturn(List.of(product(1, null)));

        assertThrows(MixedCurrencyException.class, () -> orderService.createOrder(orderForProduct(1)));

        verify(transactionManager, never()).getTransaction(any());
    }

    @Test
    void failedOrderPlacedEventWriteRollsBackTheNewOrder() {
        when(catalogClient.getCatalogProduct(List.of(1L))).thenReturn(List.of(product(1, "USD")));
        when(orderRepository.save(any(Order.class))).thenAnswer(call -> call.getArgument(0));
        doThrow(new IllegalStateException("outbox insert failed")).when(orderOutbox).orderPlaced(any());

        assertThrows(IllegalStateException.class, () -> orderService.createOrder(orderForProduct(1)));

        verify(transactionManager).rollback(transaction);
        verify(transactionManager, never()).commit(any());
    }

    @Test
    void failedOrderCancelledEventWriteRollsBackTheCancellation() {
        when(orderRepository.findForUpdateById(1L)).thenReturn(Optional.of(orderWithStatus(OrderStatus.PLACED)));
        doThrow(new IllegalStateException("outbox insert failed")).when(orderOutbox).orderCancelled(any());

        assertThrows(IllegalStateException.class, () -> orderService.cancelOrder(1L));

        verify(transactionManager).rollback(transaction);
        verify(transactionManager, never()).commit(any());
    }

    @Test
    void successfulCancellationCommitsItsTransaction() {
        when(orderRepository.findForUpdateById(1L)).thenReturn(Optional.of(orderWithStatus(OrderStatus.PLACED)));

        orderService.cancelOrder(1L);

        verify(transactionManager).commit(transaction);
        verify(transactionManager, never()).rollback(any());
    }

    @Test
    void rejectedCancellationRollsBackItsTransaction() {
        when(orderRepository.findForUpdateById(1L)).thenReturn(Optional.of(orderWithStatus(OrderStatus.CONFIRMED)));

        assertThrows(OrderStatusInvalidForCancellation.class, () -> orderService.cancelOrder(1L));

        verify(transactionManager).rollback(transaction);
        verify(transactionManager, never()).commit(any());
    }
}

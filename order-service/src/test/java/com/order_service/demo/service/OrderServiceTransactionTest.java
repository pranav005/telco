package com.order_service.demo.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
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

import com.order_service.demo.dto.OrderStatus;
import com.order_service.demo.exception.OrderStatusInvalidForCancellation;
import com.order_service.demo.models.Order;
import com.order_service.demo.repo.OrderRepository;

// The outbox will write its event in the same transaction as the status change,
// so cancelling must run inside one: commit on success, roll back on failure.
@SpringJUnitConfig(OrderServiceTransactionTest.Config.class)
class OrderServiceTransactionTest {

    @Configuration
    @EnableTransactionManagement
    static class Config {
        @Bean
        OrderService orderService() {
            return new OrderService();
        }
    }

    @Autowired
    OrderService orderService;

    @MockitoBean
    OrderRepository orderRepository;

    @MockitoBean
    CatalogClient catalogClient;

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

    @Test
    void successfulCancellationCommitsItsTransaction() {
        when(orderRepository.findById(1L)).thenReturn(Optional.of(orderWithStatus(OrderStatus.PLACED)));

        orderService.cancelOrder(1L);

        verify(transactionManager).commit(transaction);
        verify(transactionManager, never()).rollback(any());
    }

    @Test
    void rejectedCancellationRollsBackItsTransaction() {
        when(orderRepository.findById(1L)).thenReturn(Optional.of(orderWithStatus(OrderStatus.CONFIRMED)));

        assertThrows(OrderStatusInvalidForCancellation.class, () -> orderService.cancelOrder(1L));

        verify(transactionManager).rollback(transaction);
        verify(transactionManager, never()).commit(any());
    }
}

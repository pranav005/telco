package com.order_service.demo.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.order_service.demo.dto.OrderResponse;
import com.order_service.demo.dto.OrderStatus;
import com.order_service.demo.exception.CatalogNotFoundException;
import com.order_service.demo.exception.MixedCurrencyException;
import com.order_service.demo.service.OrderService;

@WebMvcTest(OrderController.class)
class OrderControllerTest {

    private static final String VALID_ORDER = """
            {"customerId": "customer-1", "items": [{"productId": 7, "quantity": 2}]}
            """;

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    OrderService orderService;

    private static OrderResponse response(long id, OrderStatus status) {
        return new OrderResponse(id, new BigDecimal("20.00"), status, "USD", List.of());
    }

    @Test
    void createReturns201WithLocationOfNewOrder() throws Exception {
        when(orderService.createOrder(any())).thenReturn(response(42L, OrderStatus.PLACED));

        mockMvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content(VALID_ORDER))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/orders/42"))
                .andExpect(jsonPath("$.orderId").value(42));
    }

    @Test
    void unknownProductIsRejectedWith422AndTheMessage() throws Exception {
        when(orderService.createOrder(any()))
                .thenThrow(new CatalogNotFoundException("Products not found for these Ids :[9]"));

        mockMvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content(VALID_ORDER))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().string("Products not found for these Ids :[9]"));
    }

    @Test
    void mixedCurrenciesAreRejectedWith422AndTheMessage() throws Exception {
        when(orderService.createOrder(any()))
                .thenThrow(new MixedCurrencyException("Products must share one currency, got: [INR, USD]"));

        mockMvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content(VALID_ORDER))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().string("Products must share one currency, got: [INR, USD]"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"customerId\": \"\", \"items\": [{\"productId\": 7, \"quantity\": 2}]}",
            "{\"customerId\": \"customer-1\", \"items\": []}",
            "{\"customerId\": \"customer-1\"}",
            "{\"customerId\": \"customer-1\", \"items\": [{\"quantity\": 2}]}",
            "{\"customerId\": \"customer-1\", \"items\": [{\"productId\": 7, \"quantity\": 0}]}",
            "{\"customerId\": \"customer-1\", \"items\": [null]}",
    })
    void invalidRequestIsRejectedWith400BeforeReachingTheService(String body) throws Exception {
        mockMvc.perform(post("/orders").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest());

        verify(orderService, never()).createOrder(any());
    }

    @Test
    void getAndCancelLiveUnderOrders() throws Exception {
        when(orderService.getOrderDetails(5L)).thenReturn(response(5L, OrderStatus.PLACED));
        when(orderService.cancelOrder(5L)).thenReturn(response(5L, OrderStatus.CANCELLED));

        mockMvc.perform(get("/orders/5")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PLACED"));
        mockMvc.perform(post("/orders/5/cancel")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));
    }
}

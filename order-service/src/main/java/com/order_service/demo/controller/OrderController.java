package com.order_service.demo.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.order_service.demo.dto.OrderRequest;
import com.order_service.demo.dto.OrderResponse;

@RestController
@RequestMapping("/order")
public class OrderController {

        
    @PostMapping
    public ResponseEntity<OrderResponse> createOrder(OrderRequest orderRequest){

        return null;
    }

    @GetMapping("/{id}")
    public OrderResponse getOrderDetails(@PathVariable String id){
        return null;
    }

    @PostMapping("/{id}/cancel")
    public OrderResponse cancelOrder(@PathVariable String id){
        return null;
    }
}

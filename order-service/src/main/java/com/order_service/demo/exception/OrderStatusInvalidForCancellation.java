package com.order_service.demo.exception;

public class OrderStatusInvalidForCancellation extends RuntimeException{
    public OrderStatusInvalidForCancellation(String message){
        super(message);
    }
}

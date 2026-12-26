package com.order_service.demo.dto;

public enum OrderStatus {
    PLACED,
    CONFIRMED,
    CANCELLED;

    public boolean isCancellable() {
        return this == PLACED;
    }
}

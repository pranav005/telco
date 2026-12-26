package com.order_service.demo.constants;

import java.util.Set;

import com.order_service.demo.dto.OrderStatus;

public class OrderConstants {
    public static final Set<OrderStatus> ALLOWED_ORDER_STATUS_FOR_CANCELLATION = Set.of(OrderStatus.PLACED);
}

package com.order_service.demo.constants;

import java.util.ArrayList;
import java.util.List;

public class OrderConstants {
    public static final List<String> ALLOWED_ORDER_STATUS_FOR_CANCELLATION = new ArrayList<>();
    static{
        ALLOWED_ORDER_STATUS_FOR_CANCELLATION.add("PLACED");
    }
}

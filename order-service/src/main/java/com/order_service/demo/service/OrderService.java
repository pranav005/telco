package com.order_service.demo.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.order_service.demo.constants.OrderConstants;
import com.order_service.demo.dto.CatalogProduct;
import com.order_service.demo.dto.OrderItemRequest;
import com.order_service.demo.dto.OrderItemResponse;
import com.order_service.demo.dto.OrderRequest;
import com.order_service.demo.dto.OrderResponse;
import com.order_service.demo.dto.OrderStatus;
import com.order_service.demo.exception.CatalogNotFoundException;
import com.order_service.demo.exception.OrderNotFoundException;
import com.order_service.demo.exception.OrderStatusInvalidForCancellation;
import com.order_service.demo.models.Order;
import com.order_service.demo.models.OrderItem;
import com.order_service.demo.repo.OrderRepository;

@Service
public class OrderService {

    @Autowired
    OrderRepository orderRepository;

    @Autowired
    CatalogClient catalogClient;

    public OrderResponse createOrder(OrderRequest orderRequest) {
        List<Long> productIds = orderRequest.items().stream()
                .map(OrderItemRequest::productId)
                .toList();
        
        List<CatalogProduct> products = callGetProducts(productIds);
        if (products == null || products.isEmpty()) {
            throw new CatalogNotFoundException("productIds are invalid");
        }

        compareAndCheckForMissingProducts(productIds, products.stream().map(CatalogProduct::id).toList());

        Map<Long, Integer> quantityByProductId = new HashMap<>();
        for (OrderItemRequest item : orderRequest.items()) {
            quantityByProductId.merge(item.productId(), item.quantity(), Integer::sum);
        }

        Map<CatalogProduct, Integer> quantityByProduct = new HashMap<>();
        for (CatalogProduct product : products) {
            quantityByProduct.put(product, quantityByProductId.get(product.id()));
        }

        LocalDate now = LocalDate.now();
        Order order = new Order(orderRequest.customerId(), OrderStatus.PLACED,
                BigDecimal.ZERO, "INR", null, now, now);
        quantityByProduct.forEach((product, quantity) -> {
            OrderItem orderItem = new OrderItem(order, product.id(), product.name(), quantity, product.price());
            order.addItem(orderItem);
        });

        Order savedOrder = orderRepository.save(order);
        List<OrderItemResponse> items = savedOrder.getOrderItems().stream()
                .map(item -> new OrderItemResponse(item.getProductId(), item.getProductName(),
                        item.getUnitPrice(), item.getQuantity()))
                .toList();

        return new OrderResponse(savedOrder.getId(), savedOrder.getTotal(), savedOrder.getStatus(),
                savedOrder.getCurrency(), items);
    }

    private void compareAndCheckForMissingProducts(List<Long> reqProductIds, List<Long> fetchedProductIds){
        List<Long> missingIds = new ArrayList<>();
        missingIds = reqProductIds.stream().filter(id -> !fetchedProductIds.contains(id)).toList();
        if(!missingIds.isEmpty()){
            throw new CatalogNotFoundException("Products not found for these Ids :"+missingIds.stream()
                                                                                        .map(String::valueOf)
                                                                                        .toString());
        }
    }

    private List<CatalogProduct> callGetProducts(List<Long> productIds){
        List<CatalogProduct> products = catalogClient.getCatalogProduct(productIds);
        return products;    
    }

    public OrderResponse getOrderDetails(Long orderId){
        Order order = orderRepository.findById(orderId)
                        .orElseThrow(() -> new OrderNotFoundException("Order not found: " + orderId));
        OrderResponse resp;
        if(null != order){        
            List<OrderItemResponse> items = order.getOrderItems().stream()
                .map(item -> new OrderItemResponse(item.getProductId(), item.getProductName(),
                        item.getUnitPrice(), item.getQuantity()))
                .toList();

            resp = new OrderResponse(order.getId(), order.getTotal(), order.getStatus(),
                order.getCurrency(), items);
            
            return resp;
        }else{
            throw new OrderNotFoundException("Order not found for orderId: "+orderId);
        }
    }

    public OrderResponse cancelOrder(Long orderId){
        Order order = orderRepository.findById(orderId)
                    .orElseThrow(() -> new OrderNotFoundException("Order not found: " + orderId));

        checkOrderStatus(order);
        OrderResponse resp;
        if(null != order){        
            order.setStatus(OrderStatus.CANCELLED);
            orderRepository.save(order);
            
            List<OrderItemResponse> items = order.getOrderItems().stream()
                .map(item -> new OrderItemResponse(item.getProductId(), item.getProductName(),
                        item.getUnitPrice(), item.getQuantity()))
                .toList();

            resp = new OrderResponse(order.getId(), order.getTotal(), order.getStatus(),
                order.getCurrency(), items);
            
            return resp;
        }else{
            throw new OrderNotFoundException("Order not found for orderId: "+orderId);
        }
    }

    private void checkOrderStatus(Order order){
        if(!OrderConstants.ALLOWED_ORDER_STATUS_FOR_CANCELLATION.contains(order.getStatus().toString())){
            throw new OrderStatusInvalidForCancellation("Status invalid for cancellation : "+order.getStatus());
        }
    }
}

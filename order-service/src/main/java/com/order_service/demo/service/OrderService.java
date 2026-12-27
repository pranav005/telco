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
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import com.order_service.demo.constants.OrderConstants;
import com.order_service.demo.dto.CatalogProduct;
import com.order_service.demo.dto.OrderItemRequest;
import com.order_service.demo.dto.OrderItemResponse;
import com.order_service.demo.dto.OrderRequest;
import com.order_service.demo.dto.OrderResponse;
import com.order_service.demo.dto.OrderStatus;
import com.order_service.demo.exception.CatalogNotFoundException;
import com.order_service.demo.exception.MixedCurrencyException;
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

    @Autowired
    OrderOutbox orderOutbox;

    @Autowired
    TransactionOperations transactionOperations;

    // Not @Transactional: the catalog lookup is a remote call and must not hold a database
    // connection while it waits. Only saving the order and its event share a transaction.
    public OrderResponse createOrder(OrderRequest orderRequest) {
        List<Long> productIds = orderRequest.items().stream()
                .map(OrderItemRequest::productId)
                .toList();
        
        List<CatalogProduct> products = callGetProducts(productIds);
        if (products == null || products.isEmpty()) {
            throw new CatalogNotFoundException("productIds are invalid");
        }

        compareAndCheckForMissingProducts(productIds, products.stream().map(CatalogProduct::id).toList());
        String currency = currencyOf(products);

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
                BigDecimal.ZERO, currency, null, now, now);
        quantityByProduct.forEach((product, quantity) -> {
            OrderItem orderItem = new OrderItem(order, product.id(), product.name(), quantity, product.price());
            order.addItem(orderItem);
        });

        return transactionOperations.execute(status -> {
            Order saved = orderRepository.save(order);
            orderOutbox.orderPlaced(saved);
            return toResponse(saved);
        });
    }

    // An order has a single currency, so every product in it must be priced in the same one.
    private String currencyOf(List<CatalogProduct> products) {
        List<String> currencies = products.stream().map(CatalogProduct::currency).distinct().toList();
        if (currencies.size() != 1 || currencies.get(0) == null) {
            throw new MixedCurrencyException("Products must share one currency, got: " + currencies);
        }
        return currencies.get(0);
    }

    private void compareAndCheckForMissingProducts(List<Long> reqProductIds, List<Long> fetchedProductIds){
        List<Long> missingIds = new ArrayList<>();
        missingIds = reqProductIds.stream().filter(id -> !fetchedProductIds.contains(id)).toList();
        if(!missingIds.isEmpty()){
            throw new CatalogNotFoundException("Products not found for these Ids :"+missingIds);
        }
    }

    private List<CatalogProduct> callGetProducts(List<Long> productIds){
        List<CatalogProduct> products = catalogClient.getCatalogProduct(productIds);
        return products;    
    }

    public OrderResponse getOrderDetails(Long orderId){
        return toResponse(findOrder(orderId));
    }

    @Transactional
    public OrderResponse cancelOrder(Long orderId){
        Order order = orderRepository.findForUpdateById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found: " + orderId));
        checkOrderStatus(order);
        order.setStatus(OrderStatus.CANCELLED);
        orderRepository.save(order);
        orderOutbox.orderCancelled(order);
        return toResponse(order);
    }

    private Order findOrder(Long orderId){
        return orderRepository.findById(orderId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found: " + orderId));
    }

    private OrderResponse toResponse(Order order){
        List<OrderItemResponse> items = order.getOrderItems().stream()
                .map(item -> new OrderItemResponse(item.getProductId(), item.getProductName(),
                        item.getUnitPrice(), item.getQuantity()))
                .toList();
        return new OrderResponse(order.getId(), order.getTotal(), order.getStatus(),
                order.getCurrency(), items);
    }

    private void checkOrderStatus(Order order){
        if(!OrderConstants.ALLOWED_ORDER_STATUS_FOR_CANCELLATION.contains(order.getStatus())){
            throw new OrderStatusInvalidForCancellation("Status invalid for cancellation : "+order.getStatus());
        }
    }
}

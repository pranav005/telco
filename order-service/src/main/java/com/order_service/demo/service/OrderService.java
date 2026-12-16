package com.order_service.demo.service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.order_service.demo.dto.CatalogProduct;
import com.order_service.demo.dto.OrderItemRequest;
import com.order_service.demo.dto.OrderRequest;
import com.order_service.demo.dto.OrderResponse;
import com.order_service.demo.models.Order;
import com.order_service.demo.models.OrderItem;
import com.order_service.demo.repo.OrderRepository;

@Service
public class OrderService {

    @Autowired
    OrderRepository orderRepository;

    @Autowired
    CatalogClient catalogClient;

    public OrderResponse createOrder(OrderRequest orderRequest){
        OrderResponse orderResponse = new OrderResponse();
        
        Order order = new Order();
        List<Long> productIds = orderRequest.items().stream().
                                map(OrderItemRequest::productId)
                                .toList();
                                
        List<CatalogProduct> products = callGetProducts(productIds);

        Map<Long, Integer> quantityByProductId = new HashMap<>();
        for (OrderItemRequest item : orderRequest.items()) {
            quantityByProductId.merge(item.productId(), item.quantity(), Integer::sum);
        }

        Map<CatalogProduct, Integer> quantityByProduct = new HashMap<>();
        for (CatalogProduct product : products) {
            quantityByProduct.put(product, quantityByProductId.get(product.id()));
        }

        if(null != products && !products.isEmpty()){
            order.setCustomerId(orderRequest.customerId());
            order.setCreatedAt(LocalDateTime.now());
            order.setUpdatedAt(LocalDateTime.now());
            order.setCurrency("INR");

            quantityByProduct.forEach((key,value)->{
                OrderItem orderItem = new OrderItem(order, key.id(), key.name(), value, key.price());
                order.addItem(orderItem);
            });
        }
        orderRepository.save(order);
        return orderResponse;
    }

    private List<CatalogProduct> callGetProducts(List<Long> productIds){
        List<CatalogProduct> products = catalogClient.getCatalogProduct(productIds);
        return products;    
    }
}

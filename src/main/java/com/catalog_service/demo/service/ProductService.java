package com.catalog_service.demo.service;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.catalog_service.demo.dto.ProductRequest;
import com.catalog_service.demo.dto.ProductResponse;
import com.catalog_service.demo.models.Product;
import com.catalog_service.demo.repository.ProductRepository;

@Service
public class ProductService {

    @Autowired
    ProductRepository productRepository;

    public List<ProductResponse> getAllProducts() {
        return productRepository.findAll().stream()
                .map(product -> new ProductResponse(product.getName(), product.getPrice(), product.getType(), product.getCurrency(), product.getStatus(), product.getCreated_at()))
                .toList();
    }

    public ProductResponse getProductById(Long id) {
        return productRepository.findById(id).map(product -> new ProductResponse(product.getName(), product.getPrice(), product.getType(), product.getCurrency(), product.getStatus(), product.getCreated_at())).orElse(null);
    }

    public void createProduct(ProductRequest productRequest) {
        Product product = new Product(productRequest.name(), productRequest.price(), productRequest.type(), productRequest.currency(), productRequest.status(), java.time.LocalDate.now());
        if(product.getPrice().compareTo(java.math.BigDecimal.ZERO) >= 0) {
            productRepository.save(product);
        } else {
            throw new IllegalArgumentException("Price cannot be negative");
        }
        productRepository.save(product);
    }
}

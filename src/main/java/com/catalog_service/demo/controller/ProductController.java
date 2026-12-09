package com.catalog_service.demo.controller;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.catalog_service.demo.dto.ProductRequest;
import com.catalog_service.demo.dto.ProductResponse;
import com.catalog_service.demo.service.ProductService;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/products")
public class ProductController {

    @Autowired
    ProductService productService;

    @GetMapping
    public ResponseEntity<List<ProductResponse>> getProducts() {
        return ResponseEntity.ok().body(productService.getAllProducts());
    }

    @PostMapping
    public ResponseEntity<String> addProduct(@Valid @RequestBody ProductRequest productRequest) {
        productService.createProduct(productRequest);
        return ResponseEntity.ok("Product added: " + productRequest.name() + " with price: " + productRequest.price());
    }

    @GetMapping("/{id}")
    public ResponseEntity<String> getProductById(@PathVariable Long id) {
        ProductResponse productResponse = productService.getProductById(id);
        if (productResponse != null) {
            return ResponseEntity.ok().body("Product found: " + productResponse.name() + " with price: " + productResponse.price());
        } else {
            return ResponseEntity.notFound().build();
        }
    }
}

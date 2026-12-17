package com.catalog_service.demo.controller;

import java.net.URI;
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
import com.catalog_service.demo.dto.SearchProductsRequest;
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
    public ResponseEntity<ProductResponse> addProduct(@Valid @RequestBody ProductRequest productRequest) {
        ProductResponse productResponse = productService.createProduct(productRequest); 
        return ResponseEntity.created(URI.create("/products/" + productResponse.id())).body(productResponse);
    }

    @GetMapping("/{id}")
    public ResponseEntity<ProductResponse> getProductById(@PathVariable Long id) {
        ProductResponse productResponse = productService.getProductById(id);
        if (productResponse != null) {
            return ResponseEntity.ok().body(productResponse);
        } else {
            return ResponseEntity.notFound().build();
        }
    }

    @PostMapping("/search")
    public ResponseEntity<List<ProductResponse>> getProductsList(@RequestBody SearchProductsRequest searchProductsRequest){
        List<ProductResponse> products = productService.getProductByIds(searchProductsRequest.productIds());
        return ResponseEntity.ok().body(products);
    }
}

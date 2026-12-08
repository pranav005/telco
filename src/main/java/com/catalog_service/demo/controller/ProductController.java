package com.catalog_service.demo.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.catalog_service.demo.dto.ProductRequest;
import com.catalog_service.demo.dto.ProductResponse;
import com.catalog_service.demo.models.Product;
import com.catalog_service.demo.repository.ProductRepository;

@RestController
@RequestMapping("/products")
public class ProductController {

    @Autowired
    ProductRepository productRepository;

    @GetMapping("/getProducts")
    public String getProducts() {
        productRepository.findAll().forEach(product -> {
            ProductResponse productResponse = new ProductResponse(product.getName(), product.getPrice());
            System.out.println("Product: " + productResponse.name() + ", Price: " + productResponse.price());
        });
        return "List of products displayed in console";
    }

    @PostMapping("/addProduct")
    public String addProduct(@RequestBody ProductRequest productRequest) {
        Product product = new Product(productRequest.name(), productRequest.price());
        productRepository.save(product);
        return "Product added: " + productRequest.name() + " with price: " + productRequest.price();
    }
}

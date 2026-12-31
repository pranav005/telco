package com.catalog_service.demo.catalog.admin;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;

/** Admin API for products and their prices (docs/catalog-redesign.md, section 8). */
@RestController
@RequestMapping("/admin/products")
public class AdminProductController {

    private final AdminProductService service;

    public AdminProductController(AdminProductService service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProductResponse createProduct(@Valid @RequestBody CreateProductRequest request) {
        return service.createProduct(request);
    }

    @PostMapping("/{productId}/prices")
    @ResponseStatus(HttpStatus.CREATED)
    public PriceVersionResponse addPrice(@PathVariable String productId, @Valid @RequestBody AddPriceRequest request) {
        return service.addPrice(productId, request);
    }
}

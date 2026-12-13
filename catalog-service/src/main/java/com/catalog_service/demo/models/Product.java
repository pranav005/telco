package com.catalog_service.demo.models;

import java.math.BigDecimal;
import java.time.LocalDate;

import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;

@Entity(name = "products")
public class Product {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    private BigDecimal price;
    private String type;
    private String currency;
    private String status;
    private LocalDate created_at;

    protected Product() {
    }

    public Product(String name, BigDecimal price, String type, String currency, String status, LocalDate created_at) {
        this.name = name;
        this.price = price;
        this.type = type;
        this.currency = currency;
        this.status = status;
        this.created_at = created_at;
    }

    public Long getId() {
        return id;
    }
    
    public String getName() {
        return name;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public void setName(String name) {
        this.name = name;
    }

    public void setPrice(BigDecimal price) {
        this.price = price;
    }

    public String getType() {
        return type;
    }

    public String getCurrency() {
        return currency;
    }

    public String getStatus() {
        return status;
    }

    public LocalDate getCreated_at() {
        return created_at;
    }
}

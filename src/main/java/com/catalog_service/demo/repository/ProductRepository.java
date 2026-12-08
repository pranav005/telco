package com.catalog_service.demo.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.catalog_service.demo.models.Product;

@Repository
public interface ProductRepository extends JpaRepository<Product, Long> {

}

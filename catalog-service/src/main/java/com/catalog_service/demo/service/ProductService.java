package com.catalog_service.demo.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.catalog_service.demo.dto.ProductRequest;
import com.catalog_service.demo.dto.ProductResponse;
import com.catalog_service.demo.exception.InvalidProductTypeException;
import com.catalog_service.demo.exception.ProductsNotFoundException;
import com.catalog_service.demo.models.Product;
import com.catalog_service.demo.models.ProductStatus;
import com.catalog_service.demo.models.ProductType;
import com.catalog_service.demo.repository.ProductRepository;

@Service
public class ProductService {

    @Autowired
    ProductRepository productRepository;

    public List<ProductResponse> getAllProducts() {
        return productRepository.findAll().stream()
                .map(product -> new ProductResponse(product.getId(), product.getName(), product.getPrice(), product.getType(), product.getCurrency(), product.getStatus()))
                .toList();
    }

    public ProductResponse getProductById(Long id) {
        return productRepository.findById(id).map(product -> 
            new ProductResponse(product.getId(), product.getName(), product.getPrice(), product.getType(), product.getCurrency(), product.getStatus()))
            .orElse(null);
    }

    private List<ProductResponse> searchProducts(List<Long> products){
        return productRepository.findAllById(products).stream()
                                .map(product -> new ProductResponse(product.getId(),product.getName(),product.getPrice(),product.getType(),product.getCurrency(),product.getStatus()))
                                .toList();
    }

    public List<ProductResponse> getProductByIds(List<Long> products){
        List<ProductResponse> responseList = new ArrayList<>();
        responseList = searchProducts(products);
        if(null != responseList && !responseList.isEmpty()){
            return responseList;
        }else{
            throw new ProductsNotFoundException(products.stream()
                                                        .map(String::valueOf)
                                                        .collect(Collectors.joining(", ", "[", "]")));
        }
    }

    public ProductResponse createProduct(ProductRequest productRequest) {
        
        String status = productRequest.status();
        if (ProductStatus.NEW.name().equals(status)) {
            status = ProductStatus.ACTIVE.name();
        }

        String requestedType = productRequest.type();
        ProductType[] allowedTypes = ProductType.values();
        if (Arrays.stream(allowedTypes).noneMatch(type -> type.name().equals(requestedType))) {
            throw new InvalidProductTypeException("Product type must be one of " + Arrays.toString(allowedTypes));
        }

        Product product = new Product(productRequest.name(), productRequest.price(), productRequest.type(), productRequest.currency(), status, java.time.LocalDate.now());

        product = productRepository.save(product);
        return new ProductResponse(product.getId(), product.getName(), product.getPrice(), product.getType(), product.getCurrency(), product.getStatus());

    }
}

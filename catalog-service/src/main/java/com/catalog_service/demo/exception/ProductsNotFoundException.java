package com.catalog_service.demo.exception;

public class ProductsNotFoundException extends RuntimeException{

    public ProductsNotFoundException(String message){
        super(message);
    }

}

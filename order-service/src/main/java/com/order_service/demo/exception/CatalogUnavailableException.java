package com.order_service.demo.exception;

public class CatalogUnavailableException extends RuntimeException{

        public CatalogUnavailableException(String message, Exception e){
            super(message, e);
        }
}

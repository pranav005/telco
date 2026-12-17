package com.order_service.demo.service;

import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import com.order_service.demo.dto.CatalogProduct;
import com.order_service.demo.dto.SearchProductsRequest;
import com.order_service.demo.exception.CatalogNotFoundException;
import com.order_service.demo.exception.CatalogUnavailableException;

@Component
public class CatalogClient {

    private final RestClient restClient;

    public CatalogClient(RestClient catalogRestClient) {
        this.restClient = catalogRestClient;
    }

    public List<CatalogProduct> getCatalogProduct(List<Long> productIds){
        try{
            return restClient.post()
                    .uri("/products/search")
                    .body(new SearchProductsRequest(productIds))
                    .retrieve()
                    .onStatus(status->status.value()==404, (request, response) -> {
                        throw new CatalogNotFoundException("productIds are invalid");
                    })
                    .body(new ParameterizedTypeReference<List<CatalogProduct>>() {});
        }catch(ResourceAccessException e){
            throw new CatalogUnavailableException("Catalog service is unavailable!",e);
        }catch(HttpServerErrorException e){
            throw new CatalogUnavailableException("Catalog service error",e);
        }
    }
}

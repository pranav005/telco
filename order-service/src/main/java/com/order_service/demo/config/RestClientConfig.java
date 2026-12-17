package com.order_service.demo.config;

import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

@Configuration
public class RestClientConfig {

    @Bean
    RestClient catalogRestClient(@Value("${catalog.url}") String catalogUrl,
                                @Value("${catalog.connect-timeout:1s}") Duration connectTimeout,
                                @Value("${catalog.read-timeout:2s}") Duration readTimeout){
        SimpleClientHttpRequestFactory fHttpRequestFactory = new SimpleClientHttpRequestFactory();
        fHttpRequestFactory.setConnectTimeout(connectTimeout);
        fHttpRequestFactory.setReadTimeout(readTimeout);

        return RestClient.builder().baseUrl(catalogUrl)
                .requestFactory(fHttpRequestFactory).build();
    }
}

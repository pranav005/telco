package com.catalog_service.demo.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.catalog_service.demo.dto.ProductRequest;
import com.catalog_service.demo.dto.ProductResponse;
import com.catalog_service.demo.service.ProductService;

@WebMvcTest(ProductController.class)
class ProductControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProductService service;

    @Test
    void createReturnsCreatedAndLocation() throws Exception {
        when(service.createProduct(any(ProductRequest.class)))
                .thenReturn(new ProductResponse(42L, "Phone", new BigDecimal("199.99"), "DEVICE", "USD","NEW"));

        mockMvc.perform(post("/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Phone","price":199.99,"type":"DEVICE","currency":"USD","status":"NEW"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, "/products/42"))
                .andExpect(jsonPath("$.id").value(42));
    }

    /** Rejecting unknown fields is scoped to the catalog admin API; this legacy endpoint keeps ignoring them. */
    @Test
    void unknownFieldsAreStillIgnoredOutsideTheAdminApi() throws Exception {
        when(service.createProduct(any(ProductRequest.class)))
                .thenReturn(new ProductResponse(42L, "Phone", new BigDecimal("199.99"), "DEVICE", "USD","NEW"));

        mockMvc.perform(post("/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Phone","price":199.99,"type":"DEVICE","currency":"USD","status":"NEW",
                                 "colour":"Blue"}
                                """))
                .andExpect(status().isCreated());
    }

    @Test
    void emptyNameReturnsFieldError() throws Exception {
        mockMvc.perform(post("/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"","price":199.99,"type":"DEVICE","currency":"USD","status":"NEW"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.name").value("Name is required"));
    }

    @Test
    void missingProductReturnsNotFound() throws Exception {
        when(service.getProductById(999L)).thenReturn(null);

        mockMvc.perform(get("/products/999"))
                .andExpect(status().isNotFound());
    }
}

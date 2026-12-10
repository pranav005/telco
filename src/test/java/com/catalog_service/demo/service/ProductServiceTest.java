package com.catalog_service.demo.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.catalog_service.demo.dto.ProductRequest;
import com.catalog_service.demo.dto.ProductResponse;
import com.catalog_service.demo.exception.InvalidProductTypeException;
import com.catalog_service.demo.models.Product;
import com.catalog_service.demo.repository.ProductRepository;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository repo;

    @InjectMocks
    private ProductService service;

    @Test
    void createSavesAndReturnsGeneratedId() {
        ProductRequest request = new ProductRequest("Phone", new BigDecimal("199.99"),
                "DEVICE", "USD", "NEW", null);
        Product savedProduct = spy(new Product("Phone", new BigDecimal("199.99"),
                "DEVICE", "USD", "ACTIVE", LocalDate.now()));
        when(savedProduct.getId()).thenReturn(42L);
        when(repo.save(any(Product.class))).thenReturn(savedProduct);

        ProductResponse response = service.createProduct(request);

        verify(repo).save(any(Product.class));
        assertThat(response.id()).isEqualTo(42L);
    }

    @Test
    void createRejectsInvalidTypeWithoutSaving() {
        ProductRequest request = new ProductRequest("Phone", new BigDecimal("199.99"),
                "OTHER", "USD", "NEW", null);

        assertThatThrownBy(() -> service.createProduct(request))
                .isInstanceOf(InvalidProductTypeException.class);
        verify(repo, never()).save(any());
    }

    @Test
    void missingIdReturnsNull() {
        when(repo.findById(999L)).thenReturn(Optional.empty());

        assertThat(service.getProductById(999L)).isNull();
    }
}

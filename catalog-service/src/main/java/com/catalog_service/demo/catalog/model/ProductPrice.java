package com.catalog_service.demo.catalog.model;

import java.math.BigDecimal;
import java.time.Instant;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SourceType;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * A versioned charge for a product, valid from {@code validFrom} until {@code validTo} (null =
 * open-ended). Table {@code product_price}. The numeric id is internal and never exposed.
 * Prices are inserted, never updated (docs/catalog-redesign.md, section 9): the only change to a
 * stored version is closing an open-ended REGULAR one ({@link #closeAt(Instant)}), so every other
 * column is mapped {@code updatable = false}. A {@link PriceKind#SALE} always has a
 * {@code validTo} (chk_product_price_sale_has_end).
 */
@Entity
@Table(name = "product_price")
public class ProductPrice {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "product_id", nullable = false, length = 64, updatable = false)
    private String productId;

    @Enumerated(EnumType.STRING)
    @Column(name = "price_kind", nullable = false, length = 16, updatable = false)
    private PriceKind kind;

    @Enumerated(EnumType.STRING)
    @Column(name = "charge_type", nullable = false, length = 16, updatable = false)
    private ChargeType chargeType;

    @Column(name = "amount", nullable = false, precision = 12, scale = 2, updatable = false)
    private BigDecimal amount;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "currency", nullable = false, length = 3, updatable = false)
    private String currency;

    /** Null means no fixed term. */
    @Column(name = "installments", updatable = false)
    private Integer installments;

    @Column(name = "valid_from", nullable = false, updatable = false)
    private Instant validFrom;

    @Column(name = "valid_to")
    private Instant validTo;

    @Column(name = "created_by", nullable = false, updatable = false)
    private String createdBy;

    @CreationTimestamp(source = SourceType.DB)
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected ProductPrice() {
    }

    public ProductPrice(String productId, PriceKind kind, ChargeType chargeType, BigDecimal amount,
            String currency, Integer installments, Instant validFrom, Instant validTo, String createdBy) {
        this.productId = productId;
        this.kind = kind;
        this.chargeType = chargeType;
        this.amount = amount;
        this.currency = currency;
        this.installments = installments;
        this.validFrom = validFrom;
        this.validTo = validTo;
        this.createdBy = createdBy;
    }

    /**
     * Ends this open-ended version at {@code end}, where its successor starts.
     *
     * @throws IllegalStateException if this version is already closed or {@code end} is not after
     *         {@code validFrom} (chk_product_price_validity)
     */
    public void closeAt(Instant end) {
        if (validTo != null) {
            throw new IllegalStateException("Price version of " + productId + " is already closed at " + validTo);
        }
        if (!end.isAfter(validFrom)) {
            throw new IllegalStateException("A price version must end after it starts: " + validFrom + " to " + end);
        }
        this.validTo = end;
    }

    public Long getId() {
        return id;
    }

    public String getProductId() {
        return productId;
    }

    public PriceKind getKind() {
        return kind;
    }

    public ChargeType getChargeType() {
        return chargeType;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public Integer getInstallments() {
        return installments;
    }

    public Instant getValidFrom() {
        return validFrom;
    }

    public Instant getValidTo() {
        return validTo;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}

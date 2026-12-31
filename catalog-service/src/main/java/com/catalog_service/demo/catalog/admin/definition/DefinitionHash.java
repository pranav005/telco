package com.catalog_service.demo.catalog.admin.definition;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.catalog_service.demo.catalog.admin.AddPriceRequest;

import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * The SHA-256 of a package's canonical definition, stored in {@code import_run_package}
 * (docs/catalog-redesign.md, section 15). Canonical means that two definitions describing the same
 * package hash alike however their JSON was written: whitespace and field order do not count,
 * {@code products} is sorted by business ID, attributes by name, price entries by their fields,
 * amounts carry two decimals, omitted lists equal empty ones, and an omitted selection equals
 * OPTIONAL. Bundles and items keep their
 * order, because an item's position is its display order.
 */
final class DefinitionHash {

    /** Its own mapper, so application-wide JSON settings cannot change stored hashes. */
    private static final JsonMapper CANONICAL_JSON = JsonMapper.builder()
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .build();

    private static final Comparator<AddPriceRequest> PRICE_ORDER = Comparator
            .comparing(AddPriceRequest::validFrom, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(AddPriceRequest::validTo, Comparator.nullsFirst(Comparator.naturalOrder()))
            .thenComparing(AddPriceRequest::chargeType)
            .thenComparing(AddPriceRequest::amount)
            .thenComparing(AddPriceRequest::currency)
            .thenComparing(AddPriceRequest::installments, Comparator.nullsFirst(Comparator.naturalOrder()));

    private DefinitionHash() {
    }

    /** Lower-case hex SHA-256 of the canonical JSON of {@code definition}, 64 characters. */
    static String sha256(PackageDefinition definition) {
        byte[] json = CANONICAL_JSON.writeValueAsString(canonical(definition)).getBytes(StandardCharsets.UTF_8);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every Java runtime provides SHA-256", e);
        }
    }

    static PackageDefinition canonical(PackageDefinition definition) {
        List<ProductDefinition> products = definition.productsOrEmpty().stream()
                .sorted(Comparator.comparing(ProductDefinition::productId))
                .map(DefinitionHash::canonical)
                .toList();
        List<BundleDefinition> bundles = definition.bundlesOrEmpty().stream().map(DefinitionHash::canonical).toList();
        return new PackageDefinition(definition.schemaVersion(), definition.packageId(), definition.name(), products,
                bundles);
    }

    private static ProductDefinition canonical(ProductDefinition product) {
        Map<String, String> attributes = new TreeMap<>(product.attributesOrEmpty());
        List<AddPriceRequest> prices = product.pricesOrEmpty().stream()
                .map(price -> new AddPriceRequest(price.chargeType(), twoDecimals(price.amount()),
                        price.currency(), price.installments(), price.validFrom(), price.validTo()))
                .sorted(PRICE_ORDER)
                .toList();
        return new ProductDefinition(product.productId(), product.name(), product.productType(), attributes, prices);
    }

    private static BundleDefinition canonical(BundleDefinition bundle) {
        List<DefinitionItem> items = bundle.itemsOrEmpty().stream()
                .<DefinitionItem>map(item -> switch (item) {
                    case BundleDefinition nested -> canonical(nested);
                    case ProductItem product -> new ProductItem(product.productId(), product.selectionOrDefault());
                })
                .toList();
        return new BundleDefinition(bundle.bundleId(), bundle.name(), bundle.type(), bundle.required(),
                bundle.minSelect(), bundle.maxSelect(), items);
    }

    /** Amounts are validated to two decimals at most, so scaling to two never rounds. */
    private static BigDecimal twoDecimals(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.UNNECESSARY);
    }
}

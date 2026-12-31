package com.catalog_service.demo.catalog.rules;

import static com.catalog_service.demo.catalog.model.BundleType.PAYMENT;
import static com.catalog_service.demo.catalog.model.BundleType.SERVICE;
import static com.catalog_service.demo.catalog.model.BundleType.SPECIFICATION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.catalog_service.demo.catalog.model.BundleType;
import com.catalog_service.demo.catalog.model.CatalogProductType;
import com.catalog_service.demo.catalog.model.PriceKind;
import com.catalog_service.demo.catalog.rules.PackageStructure.BundleNode;
import com.catalog_service.demo.catalog.rules.PackageStructure.PriceVersion;
import com.catalog_service.demo.catalog.rules.PackageStructure.ProductNode;

/**
 * The publish rules S1-S10 (docs/catalog-redesign.md, section 6), one rule broken at a time on
 * otherwise valid fixtures: the iPhone example of section 4 and the nested example. S3 is
 * enforced by the database and is not checked here.
 */
class PublishRulesTest {

    private static final Instant NOW = Instant.parse("2026-11-01T00:00:00Z");
    private static final Instant EARLIER = Instant.parse("2026-10-01T00:00:00Z");
    private static final Instant LATER = Instant.parse("2027-01-01T00:00:00Z");

    private final List<BundleNode> bundles = new ArrayList<>();
    private final List<ProductNode> products = new ArrayList<>();
    private final Map<String, List<PriceVersion>> prices = new HashMap<>();

    /** The iPhone example (section 4), every PAYMENT product priced in INR from before NOW. */
    private void iphone() {
        bundles.add(bundle("BND_IPHONE_17_BLUE_SPEC", SPECIFICATION, null, 1, 1, 1));
        bundles.add(bundle("BND_PAYMENT_OPTIONS", PAYMENT, null, 1, 1, 2));
        bundles.add(new BundleNode("BND_DEVICE_INSURANCE", SERVICE, null, false, 1, 1, 3));
        product("BND_IPHONE_17_BLUE_SPEC", "SPEC_IPHONE_17_BLUE", CatalogProductType.SPECIFICATION, 1);
        pricedPayment("BND_PAYMENT_OPTIONS", "PO_OTC_IPHONE_17", 1);
        pricedPayment("BND_PAYMENT_OPTIONS", "PO_12_IPHONE_17", 2);
        pricedPayment("BND_PAYMENT_OPTIONS", "PO_24_IPHONE_17", 3);
        pricedPayment("BND_PAYMENT_OPTIONS", "PO_36_IPHONE_17", 4);
        pricedPayment("BND_DEVICE_INSURANCE", "PO_INS_MONTHLY_IP17", 1);
    }

    @Test
    void iphoneExamplePassesEveryRule() {
        iphone();

        assertThat(check()).isEmpty();
    }

    @Test
    void nestedExamplePassesEveryRule() {
        bundles.add(bundle("BND_SPEC", SPECIFICATION, null, 1, 1, 1));
        product("BND_SPEC", "SPEC_X", CatalogProductType.SPECIFICATION, 1);
        bundles.add(new BundleNode("BND_PROTECTION", SERVICE, null, false, 1, null, 2));
        product("BND_PROTECTION", "SRV_SCREEN_REPLACEMENT", CatalogProductType.SERVICE, 1);
        bundles.add(new BundleNode("BND_DEVICE_INSURANCE", SERVICE, "BND_PROTECTION", false, 1, 1, 2));
        pricedPayment("BND_DEVICE_INSURANCE", "PO_INS_MONTHLY", 1);
        bundles.add(bundle("BND_PAYMENT_OPTIONS", PAYMENT, null, 1, 1, 3));
        pricedPayment("BND_PAYMENT_OPTIONS", "PO_OTC", 1);

        assertThat(check()).isEmpty();
    }

    @Test
    void s1FailsWhenThePackageHasNoTopLevelBundle() {
        // With no bundle at all there is no SPECIFICATION bundle either, so S4 fails too.
        assertThat(check()).extracting(RuleViolation::rule).containsExactly("S1", "S4");
    }

    @Test
    void s2FailsWhenABundleHoldsNoItem() {
        iphone();
        bundles.add(new BundleNode("BND_EMPTY", SERVICE, null, false, 0, null, 4));

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S2");
            assertThat(violation.bundleId()).isEqualTo("BND_EMPTY");
        });
    }

    @Test
    void s2FailsWhenABundleHoldsFewerPickableItemsThanMinSelect() {
        iphone();
        replaceBundle(bundle("BND_PAYMENT_OPTIONS", PAYMENT, null, 5, null, 2));

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S2");
            assertThat(violation.bundleId()).isEqualTo("BND_PAYMENT_OPTIONS");
        });
    }

    @Test
    void s2CountsAChildBundleThatCanBeSatisfiedAsAPickableItem() {
        iphone();
        bundles.add(new BundleNode("BND_PROTECTION", SERVICE, null, false, 2, null, 4));
        product("BND_PROTECTION", "SRV_SCREEN_REPLACEMENT", CatalogProductType.SERVICE, 1);
        bundles.add(new BundleNode("BND_CARE", SERVICE, "BND_PROTECTION", false, 1, 1, 2));
        product("BND_CARE", "SRV_CARE", CatalogProductType.SERVICE, 1);

        assertThat(check()).isEmpty();
    }

    @Test
    void s2DoesNotCountAChildBundleThatCannotBeSatisfied() {
        iphone();
        bundles.add(new BundleNode("BND_PROTECTION", SERVICE, null, false, 2, null, 4));
        product("BND_PROTECTION", "SRV_SCREEN_REPLACEMENT", CatalogProductType.SERVICE, 1);
        bundles.add(new BundleNode("BND_CARE", SERVICE, "BND_PROTECTION", false, 2, null, 2));
        product("BND_CARE", "SRV_CARE", CatalogProductType.SERVICE, 1);

        assertThat(check()).extracting(RuleViolation::rule, RuleViolation::bundleId).containsExactly(
                tuple("S2", "BND_PROTECTION"),
                tuple("S2", "BND_CARE"));
    }

    @Test
    void s2DoesNotCountAnInactiveProductAsPickable() {
        iphone();
        products.removeIf(node -> node.productId().equals("PO_INS_MONTHLY_IP17"));
        products.add(new ProductNode("BND_DEVICE_INSURANCE", "PO_INS_MONTHLY_IP17", CatalogProductType.PAYMENT,
                false, 1));

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S2");
            assertThat(violation.bundleId()).isEqualTo("BND_DEVICE_INSURANCE");
        });
    }

    @Test
    void s4FailsWithoutATopLevelSpecificationBundle() {
        iphone();
        bundles.removeIf(node -> node.bundleId().equals("BND_IPHONE_17_BLUE_SPEC"));
        products.removeIf(node -> node.bundleId().equals("BND_IPHONE_17_BLUE_SPEC"));

        assertThat(check()).extracting(RuleViolation::rule).containsExactly("S4");
    }

    @Test
    void s4FailsWithTwoTopLevelSpecificationBundles() {
        iphone();
        bundles.add(bundle("BND_SECOND_SPEC", SPECIFICATION, null, 1, 1, 4));
        product("BND_SECOND_SPEC", "SPEC_SECOND", CatalogProductType.SPECIFICATION, 1);

        assertThat(check()).extracting(RuleViolation::rule).containsExactly("S4");
    }

    @Test
    void s4FailsWhenTheSpecificationBundleHoldsTwoSpecificationProducts() {
        iphone();
        product("BND_IPHONE_17_BLUE_SPEC", "SPEC_SECOND", CatalogProductType.SPECIFICATION, 2);

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S4");
            assertThat(violation.bundleId()).isEqualTo("BND_IPHONE_17_BLUE_SPEC");
        });
    }

    @Test
    void s4FailsWhenTheSpecificationBundleHoldsNoSpecificationProduct() {
        iphone();
        products.removeIf(node -> node.bundleId().equals("BND_IPHONE_17_BLUE_SPEC"));
        product("BND_IPHONE_17_BLUE_SPEC", "SRV_NOT_A_SPEC", CatalogProductType.SERVICE, 1);

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S4");
            assertThat(violation.bundleId()).isEqualTo("BND_IPHONE_17_BLUE_SPEC");
        });
    }

    @Test
    void s5FailsWhenAPaymentBundleHoldsNoPaymentProduct() {
        iphone();
        bundles.add(bundle("BND_MORE_PAYMENT", PAYMENT, null, 1, 1, 4));
        product("BND_MORE_PAYMENT", "SRV_FREE", CatalogProductType.SERVICE, 1);

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S5");
            assertThat(violation.bundleId()).isEqualTo("BND_MORE_PAYMENT");
        });
    }

    @Test
    void s6FailsWhenAPaymentProductHasNoPrice() {
        iphone();
        prices.remove("PO_24_IPHONE_17");

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S6");
            assertThat(violation.productId()).isEqualTo("PO_24_IPHONE_17");
        });
    }

    @Test
    void s6FailsWhenAPaymentProductsOnlyPricesStartLaterOrHaveEnded() {
        iphone();
        prices.put("PO_24_IPHONE_17", List.of(new PriceVersion(PriceKind.REGULAR, "INR", LATER, null)));
        prices.put("PO_36_IPHONE_17", List.of(new PriceVersion(PriceKind.REGULAR, "INR", EARLIER, NOW)));

        assertThat(check()).extracting(RuleViolation::rule, RuleViolation::productId).containsExactly(
                tuple("S6", "PO_24_IPHONE_17"),
                tuple("S6", "PO_36_IPHONE_17"));
    }

    @Test
    void s6AcceptsASaleAsThePriceValidAtTheInstant() {
        iphone();
        prices.put("PO_24_IPHONE_17", List.of(new PriceVersion(PriceKind.SALE, "INR", EARLIER, LATER)));

        assertThat(check()).isEmpty();
    }

    @Test
    void s7FailsWhenPricesOfThePackageUseTwoCurrencies() {
        iphone();
        prices.put("PO_24_IPHONE_17", List.of(new PriceVersion(PriceKind.REGULAR, "USD", EARLIER, null)));

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S7");
            assertThat(violation.message()).contains("INR", "USD");
        });
    }

    /** "All prices in the package": every stored version counts, not only those in effect. */
    @Test
    void s7CountsEveryPriceVersionIncludingOnesNotInEffect() {
        iphone();
        prices.put("PO_24_IPHONE_17", List.of(
                new PriceVersion(PriceKind.REGULAR, "USD", Instant.parse("2026-01-01T00:00:00Z"), EARLIER),
                new PriceVersion(PriceKind.REGULAR, "INR", EARLIER, null)));

        assertThat(check()).extracting(RuleViolation::rule).containsExactly("S7");
    }

    @Test
    void s8FailsWhenParentBundlesFormACycle() {
        iphone();
        bundles.add(new BundleNode("BND_A", SERVICE, "BND_B", false, 0, null, 1));
        bundles.add(new BundleNode("BND_B", SERVICE, "BND_A", false, 0, null, 1));
        product("BND_A", "SRV_A", CatalogProductType.SERVICE, 2);
        product("BND_B", "SRV_B", CatalogProductType.SERVICE, 2);

        assertThat(check()).extracting(RuleViolation::rule, RuleViolation::bundleId).containsExactly(
                tuple("S8", "BND_A"),
                tuple("S8", "BND_B"));
    }

    @Test
    void s9AcceptsBundlesNestedFiveLevelsBelowThePackage() {
        iphone();
        nestedChain(5);

        assertThat(check()).isEmpty();
    }

    @Test
    void s9FailsWhenABundleIsNestedSixLevelsBelowThePackage() {
        iphone();
        nestedChain(6);

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S9");
            assertThat(violation.bundleId()).isEqualTo("BND_LEVEL_6");
        });
    }

    @Test
    void s10FailsWhenAProductAndAChildBundleOfOneBundleShareADisplayOrder() {
        iphone();
        bundles.add(new BundleNode("BND_PROTECTION", SERVICE, null, false, 1, null, 4));
        product("BND_PROTECTION", "SRV_SCREEN_REPLACEMENT", CatalogProductType.SERVICE, 1);
        bundles.add(new BundleNode("BND_CARE", SERVICE, "BND_PROTECTION", false, 1, 1, 1));
        product("BND_CARE", "SRV_CARE", CatalogProductType.SERVICE, 1);

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S10");
            assertThat(violation.bundleId()).isEqualTo("BND_PROTECTION");
        });
    }

    @Test
    void everyBrokenRuleIsReportedTogether() {
        iphone();
        bundles.add(new BundleNode("BND_EMPTY", SERVICE, null, false, 0, null, 4));
        prices.remove("PO_12_IPHONE_17");
        prices.put("PO_24_IPHONE_17", List.of(new PriceVersion(PriceKind.REGULAR, "USD", EARLIER, null)));
        product("BND_IPHONE_17_BLUE_SPEC", "SPEC_SECOND", CatalogProductType.SPECIFICATION, 2);

        assertThat(check()).extracting(RuleViolation::rule).containsExactly("S2", "S4", "S6", "S7");
    }

    /** A chain of SERVICE bundles below BND_DEVICE_INSURANCE's sibling, the deepest at {@code levels}. */
    private void nestedChain(int levels) {
        String parent = null;
        for (int level = 1; level <= levels; level++) {
            String id = "BND_LEVEL_" + level;
            bundles.add(new BundleNode(id, SERVICE, parent, false, 0, null, parent == null ? 4 : 2));
            product(id, "SRV_LEVEL_" + level, CatalogProductType.SERVICE, 1);
            parent = id;
        }
    }

    private List<RuleViolation> check() {
        return PublishRules.check(new PackageStructure(bundles, products, prices), NOW);
    }

    private void replaceBundle(BundleNode replacement) {
        bundles.replaceAll(node -> node.bundleId().equals(replacement.bundleId()) ? replacement : node);
    }

    private static BundleNode bundle(String bundleId, BundleType type, String parent, int min, Integer max,
            int order) {
        return new BundleNode(bundleId, type, parent, true, min, max, order);
    }

    private void product(String bundleId, String productId, CatalogProductType type, int order) {
        products.add(new ProductNode(bundleId, productId, type, true, order));
    }

    private void pricedPayment(String bundleId, String productId, int order) {
        product(bundleId, productId, CatalogProductType.PAYMENT, order);
        prices.put(productId, List.of(new PriceVersion(PriceKind.REGULAR, "INR", EARLIER, null)));
    }
}

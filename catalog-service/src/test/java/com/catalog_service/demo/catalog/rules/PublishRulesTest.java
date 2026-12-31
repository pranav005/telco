package com.catalog_service.demo.catalog.rules;

import static com.catalog_service.demo.catalog.model.BundleType.PAYMENT;
import static com.catalog_service.demo.catalog.model.BundleType.SERVICE;
import static com.catalog_service.demo.catalog.model.BundleType.SPECIFICATION;
import static com.catalog_service.demo.catalog.model.ProductSelection.DEFAULT;
import static com.catalog_service.demo.catalog.model.ProductSelection.MANDATORY;
import static com.catalog_service.demo.catalog.model.ProductSelection.OPTIONAL;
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
import com.catalog_service.demo.catalog.model.ProductSelection;
import com.catalog_service.demo.catalog.rules.PackageStructure.BundleNode;
import com.catalog_service.demo.catalog.rules.PackageStructure.PriceVersion;
import com.catalog_service.demo.catalog.rules.PackageStructure.ProductNode;

/**
 * The publish rules S1-S10 (docs/catalog-redesign.md, section 6), one rule broken at a time on
 * otherwise valid fixtures: the iPhone example of section 4 and the nested example. S3 is
 * enforced by the database and is not checked here. Bundle types are labels only: no rule depends
 * on them.
 */
class PublishRulesTest {

    private static final Instant NOW = Instant.parse("2026-11-01T00:00:00Z");
    private static final Instant EARLIER = Instant.parse("2026-10-01T00:00:00Z");
    private static final Instant LATER = Instant.parse("2027-01-01T00:00:00Z");

    private final List<BundleNode> bundles = new ArrayList<>();
    private final List<ProductNode> products = new ArrayList<>();
    private final Map<String, List<PriceVersion>> prices = new HashMap<>();

    /**
     * The iPhone example (section 4): the specification is MANDATORY, the 12-month plan is the
     * DEFAULT of the required 1:1 payment options, and the optional insurance pre-selects
     * nothing. Every PAYMENT product is priced in INR from before NOW.
     */
    private void iphone() {
        bundles.add(required("BND_IPHONE_17_BLUE_SPEC", SPECIFICATION, null, 1, 1, 1));
        bundles.add(required("BND_PAYMENT_OPTIONS", PAYMENT, null, 1, 1, 2));
        bundles.add(optional("BND_DEVICE_INSURANCE", SERVICE, null, 1, 1, 3));
        product("BND_IPHONE_17_BLUE_SPEC", "SPEC_IPHONE_17_BLUE", CatalogProductType.SPECIFICATION, MANDATORY, 1);
        pricedPayment("BND_PAYMENT_OPTIONS", "PO_OTC_IPHONE_17", OPTIONAL, 1);
        pricedPayment("BND_PAYMENT_OPTIONS", "PO_12_IPHONE_17", DEFAULT, 2);
        pricedPayment("BND_PAYMENT_OPTIONS", "PO_24_IPHONE_17", OPTIONAL, 3);
        pricedPayment("BND_PAYMENT_OPTIONS", "PO_36_IPHONE_17", OPTIONAL, 4);
        pricedPayment("BND_DEVICE_INSURANCE", "PO_INS_MONTHLY_IP17", OPTIONAL, 1);
    }

    @Test
    void iphoneExamplePassesEveryRule() {
        iphone();

        assertThat(check()).isEmpty();
    }

    @Test
    void nestedExamplePassesEveryRule() {
        bundles.add(required("BND_SPEC", SPECIFICATION, null, 1, 1, 1));
        product("BND_SPEC", "SPEC_X", CatalogProductType.SPECIFICATION, MANDATORY, 1);
        bundles.add(optional("BND_PROTECTION", SERVICE, null, 1, null, 2));
        product("BND_PROTECTION", "SRV_SCREEN_REPLACEMENT", CatalogProductType.SERVICE, OPTIONAL, 1);
        bundles.add(optional("BND_DEVICE_INSURANCE", SERVICE, "BND_PROTECTION", 1, 1, 2));
        pricedPayment("BND_DEVICE_INSURANCE", "PO_INS_MONTHLY", OPTIONAL, 1);
        bundles.add(required("BND_PAYMENT_OPTIONS", PAYMENT, null, 1, 1, 3));
        pricedPayment("BND_PAYMENT_OPTIONS", "PO_OTC", DEFAULT, 1);

        assertThat(check()).isEmpty();
    }

    /** With S4 and S5 no longer about types, a package needs neither a specification nor a payment bundle. */
    @Test
    void aPackageOfOneServiceBundlePassesEveryRule() {
        bundles.add(required("BND_CARE", SERVICE, null, 1, 1, 1));
        product("BND_CARE", "SRV_CARE", CatalogProductType.SERVICE, MANDATORY, 1);

        assertThat(check()).isEmpty();
    }

    @Test
    void s1FailsWhenThePackageHasNoTopLevelBundle() {
        assertThat(check()).extracting(RuleViolation::rule).containsExactly("S1");
    }

    @Test
    void s2FailsWhenABundleHoldsNoItem() {
        iphone();
        bundles.add(optional("BND_EMPTY", SERVICE, null, 0, null, 4));

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S2");
            assertThat(violation.bundleId()).isEqualTo("BND_EMPTY");
        });
    }

    @Test
    void s2FailsWhenABundleHoldsFewerPickableItemsThanMinSelect() {
        iphone();
        bundles.add(optional("BND_PROTECTION", SERVICE, null, 2, null, 4));
        product("BND_PROTECTION", "SRV_SCREEN_REPLACEMENT", CatalogProductType.SERVICE, OPTIONAL, 1);

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S2");
            assertThat(violation.bundleId()).isEqualTo("BND_PROTECTION");
        });
    }

    @Test
    void s2CountsProductsOfEverySelectionAsPickable() {
        iphone();
        bundles.add(optional("BND_PROTECTION", SERVICE, null, 2, null, 4));
        product("BND_PROTECTION", "SRV_SCREEN_REPLACEMENT", CatalogProductType.SERVICE, OPTIONAL, 1);
        product("BND_PROTECTION", "SRV_CARE", CatalogProductType.SERVICE, MANDATORY, 2);

        assertThat(check()).isEmpty();
    }

    @Test
    void s2CountsAChildBundleThatCanBeSatisfiedAsAPickableItem() {
        iphone();
        bundles.add(optional("BND_PROTECTION", SERVICE, null, 2, null, 4));
        product("BND_PROTECTION", "SRV_SCREEN_REPLACEMENT", CatalogProductType.SERVICE, OPTIONAL, 1);
        bundles.add(optional("BND_CARE", SERVICE, "BND_PROTECTION", 1, 1, 2));
        product("BND_CARE", "SRV_CARE", CatalogProductType.SERVICE, OPTIONAL, 1);

        assertThat(check()).isEmpty();
    }

    @Test
    void s2DoesNotCountAChildBundleThatCannotBeSatisfied() {
        iphone();
        bundles.add(optional("BND_PROTECTION", SERVICE, null, 2, null, 4));
        product("BND_PROTECTION", "SRV_SCREEN_REPLACEMENT", CatalogProductType.SERVICE, OPTIONAL, 1);
        bundles.add(optional("BND_CARE", SERVICE, "BND_PROTECTION", 2, null, 2));
        product("BND_CARE", "SRV_CARE", CatalogProductType.SERVICE, OPTIONAL, 1);

        assertThat(check()).extracting(RuleViolation::rule, RuleViolation::bundleId).containsExactly(
                tuple("S2", "BND_PROTECTION"),
                tuple("S2", "BND_CARE"));
    }

    @Test
    void s2DoesNotCountAnInactiveProductAsPickable() {
        iphone();
        products.removeIf(node -> node.productId().equals("PO_INS_MONTHLY_IP17"));
        products.add(new ProductNode("BND_DEVICE_INSURANCE", "PO_INS_MONTHLY_IP17", CatalogProductType.PAYMENT,
                OPTIONAL, false, 1));

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S2");
            assertThat(violation.bundleId()).isEqualTo("BND_DEVICE_INSURANCE");
        });
    }

    @Test
    void s4FailsWhenARequiredBundlePreselectsFewerItemsThanMinSelect() {
        iphone();
        setSelection("PO_12_IPHONE_17", OPTIONAL);

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S4");
            assertThat(violation.bundleId()).isEqualTo("BND_PAYMENT_OPTIONS");
        });
    }

    @Test
    void s4FailsWhenARequiredBundlePreselectsMoreItemsThanMaxSelect() {
        iphone();
        setSelection("PO_24_IPHONE_17", MANDATORY);

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S4");
            assertThat(violation.bundleId()).isEqualTo("BND_PAYMENT_OPTIONS");
            assertThat(violation.message()).contains("2", "max_select 1");
        });
    }

    @Test
    void s4AcceptsARequiredBundleWithoutAnUpperLimit() {
        iphone();
        bundles.add(required("BND_EXTRAS", SERVICE, null, 1, null, 4));
        product("BND_EXTRAS", "SRV_CASE", CatalogProductType.SERVICE, DEFAULT, 1);
        product("BND_EXTRAS", "SRV_CHARGER", CatalogProductType.SERVICE, MANDATORY, 2);
        product("BND_EXTRAS", "SRV_FILM", CatalogProductType.SERVICE, OPTIONAL, 3);

        assertThat(check()).isEmpty();
    }

    @Test
    void s4CountsARequiredChildBundleAsPreselected() {
        iphone();
        bundles.add(required("BND_PROTECTION", SERVICE, null, 1, 1, 4));
        product("BND_PROTECTION", "SRV_SCREEN_REPLACEMENT", CatalogProductType.SERVICE, OPTIONAL, 1);
        bundles.add(required("BND_CARE", SERVICE, "BND_PROTECTION", 1, 1, 2));
        product("BND_CARE", "SRV_CARE", CatalogProductType.SERVICE, MANDATORY, 1);

        assertThat(check()).isEmpty();
    }

    @Test
    void s4DoesNotCountAnOptionalChildBundleAsPreselected() {
        iphone();
        bundles.add(required("BND_PROTECTION", SERVICE, null, 1, 1, 4));
        product("BND_PROTECTION", "SRV_SCREEN_REPLACEMENT", CatalogProductType.SERVICE, OPTIONAL, 1);
        bundles.add(optional("BND_CARE", SERVICE, "BND_PROTECTION", 1, 1, 2));
        product("BND_CARE", "SRV_CARE", CatalogProductType.SERVICE, OPTIONAL, 1);

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S4");
            assertThat(violation.bundleId()).isEqualTo("BND_PROTECTION");
        });
    }

    @Test
    void s4DoesNotApplyToAnOptionalBundle() {
        iphone();
        // Offered with nothing pre-selected: its cardinality applies only once the customer takes it.
        replaceBundle(optional("BND_DEVICE_INSURANCE", SERVICE, null, 1, 1, 3));

        assertThat(check()).isEmpty();
    }

    @Test
    void s5FailsWhenAnOptionalBundleHasADefaultProduct() {
        iphone();
        setSelection("PO_INS_MONTHLY_IP17", DEFAULT);

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S5");
            assertThat(violation.bundleId()).isEqualTo("BND_DEVICE_INSURANCE");
            assertThat(violation.productId()).isEqualTo("PO_INS_MONTHLY_IP17");
        });
    }

    @Test
    void s5AllowsAMandatoryProductInAnOptionalBundle() {
        iphone();
        // Taking the insurance brings this product along; until then nothing is pre-selected.
        setSelection("PO_INS_MONTHLY_IP17", MANDATORY);

        assertThat(check()).isEmpty();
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
        bundles.add(optional("BND_A", SERVICE, "BND_B", 0, null, 1));
        bundles.add(optional("BND_B", SERVICE, "BND_A", 0, null, 1));
        product("BND_A", "SRV_A", CatalogProductType.SERVICE, OPTIONAL, 2);
        product("BND_B", "SRV_B", CatalogProductType.SERVICE, OPTIONAL, 2);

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
        bundles.add(optional("BND_PROTECTION", SERVICE, null, 1, null, 4));
        product("BND_PROTECTION", "SRV_SCREEN_REPLACEMENT", CatalogProductType.SERVICE, OPTIONAL, 1);
        bundles.add(optional("BND_CARE", SERVICE, "BND_PROTECTION", 1, 1, 1));
        product("BND_CARE", "SRV_CARE", CatalogProductType.SERVICE, OPTIONAL, 1);

        assertThat(check()).singleElement().satisfies(violation -> {
            assertThat(violation.rule()).isEqualTo("S10");
            assertThat(violation.bundleId()).isEqualTo("BND_PROTECTION");
        });
    }

    @Test
    void everyBrokenRuleIsReportedTogether() {
        iphone();
        bundles.add(optional("BND_EMPTY", SERVICE, null, 0, null, 4));
        setSelection("PO_12_IPHONE_17", OPTIONAL);
        setSelection("PO_INS_MONTHLY_IP17", DEFAULT);
        prices.remove("PO_24_IPHONE_17");
        prices.put("PO_36_IPHONE_17", List.of(new PriceVersion(PriceKind.REGULAR, "USD", EARLIER, null)));

        assertThat(check()).extracting(RuleViolation::rule).containsExactly("S2", "S4", "S5", "S6", "S7");
    }

    /** A chain of optional SERVICE bundles below the top level, the deepest at {@code levels}. */
    private void nestedChain(int levels) {
        String parent = null;
        for (int level = 1; level <= levels; level++) {
            String id = "BND_LEVEL_" + level;
            bundles.add(optional(id, SERVICE, parent, 0, null, parent == null ? 4 : 2));
            product(id, "SRV_LEVEL_" + level, CatalogProductType.SERVICE, OPTIONAL, 1);
            parent = id;
        }
    }

    private List<RuleViolation> check() {
        return PublishRules.check(new PackageStructure(bundles, products, prices), NOW);
    }

    private void replaceBundle(BundleNode replacement) {
        bundles.replaceAll(node -> node.bundleId().equals(replacement.bundleId()) ? replacement : node);
    }

    private void setSelection(String productId, ProductSelection selection) {
        products.replaceAll(node -> node.productId().equals(productId)
                ? new ProductNode(node.bundleId(), node.productId(), node.type(), selection, node.active(),
                        node.displayOrder())
                : node);
    }

    private static BundleNode required(String bundleId, BundleType type, String parent, int min, Integer max,
            int order) {
        return new BundleNode(bundleId, type, parent, true, min, max, order);
    }

    private static BundleNode optional(String bundleId, BundleType type, String parent, int min, Integer max,
            int order) {
        return new BundleNode(bundleId, type, parent, false, min, max, order);
    }

    private void product(String bundleId, String productId, CatalogProductType type, ProductSelection selection,
            int order) {
        products.add(new ProductNode(bundleId, productId, type, selection, true, order));
    }

    private void pricedPayment(String bundleId, String productId, ProductSelection selection, int order) {
        product(bundleId, productId, CatalogProductType.PAYMENT, selection, order);
        prices.put(productId, List.of(new PriceVersion(PriceKind.REGULAR, "INR", EARLIER, null)));
    }
}

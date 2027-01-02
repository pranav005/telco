package com.catalog_service.demo.catalog.release.workbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.catalog_service.demo.catalog.admin.Violation;
import com.catalog_service.demo.catalog.model.BundleType;
import com.catalog_service.demo.catalog.model.CatalogProductType;
import com.catalog_service.demo.catalog.model.ChargePeriod;
import com.catalog_service.demo.catalog.model.ChargeType;
import com.catalog_service.demo.catalog.model.ProductSelection;
import com.catalog_service.demo.catalog.model.SubscriptionType;
import com.catalog_service.demo.catalog.model.UsageUnit;
import com.catalog_service.demo.catalog.release.definition.BundleDefinition;
import com.catalog_service.demo.catalog.release.definition.BundleNode;
import com.catalog_service.demo.catalog.release.definition.ChargeDefinition;
import com.catalog_service.demo.catalog.release.definition.ChargeDefinition.PriceVersion;
import com.catalog_service.demo.catalog.release.definition.PackageDefinition;
import com.catalog_service.demo.catalog.release.definition.ProductDefinition;
import com.catalog_service.demo.catalog.release.definition.ProductDefinition.Attribute;
import com.catalog_service.demo.catalog.release.definition.ProductNode;
import com.catalog_service.demo.catalog.release.definition.ReleaseDefinition;
import com.catalog_service.demo.catalog.release.workbook.WorkbookDefinitions.Result;

/** Workbook rows to package definitions, and the workbook's 422 rules (docs/catalog-redesign.md, section 15). */
class WorkbookDefinitionsTest {

    /** The upload time: price versions may not start before it, and an empty valid_from starts at it. */
    private static final Instant NOW = Instant.parse("2027-03-01T00:00:00Z");

    /**
     * A phone package: a specification bundle with the phone and its attributes, and a payment bundle
     * with two payment plans and a nested, optional insurance bundle. Rows are not in ID order, and
     * the payment plans' rows not in sort order.
     */
    @Test
    void aPackageWithNestedBundlesBuildsTheExpectedDefinitionWithoutViolations() {
        Rows rows = new Rows()
                .offering("PKG_PHONE", 3, "Phone", false, SubscriptionType.DEVICE)
                .bundle("PKG_PHONE", "BND_SPEC", BundleType.SPECIFICATION, "Phone spec", 1, 1, 1)
                .bundle("PKG_PHONE", "BND_PAYMENT", BundleType.PAYMENT, "Payment options", 1, 1, 2)
                .bundle("BND_PAYMENT", "BND_INSURANCE", BundleType.SERVICE, "Insurance", 0, null, 3)
                .product("BND_SPEC", "SPEC_PHONE", CatalogProductType.SPECIFICATION, "Phone", ProductSelection.MANDATORY, 1)
                .product("BND_PAYMENT", "PO_24", CatalogProductType.PAYMENT, "24 payments", ProductSelection.OPTIONAL, 2)
                .product("BND_PAYMENT", "PO_12", CatalogProductType.PAYMENT, "12 payments", ProductSelection.DEFAULT, 1)
                .product("BND_INSURANCE", "PO_INS", CatalogProductType.SERVICE, "Cover", ProductSelection.OPTIONAL, 1)
                .attribute("SPEC_PHONE", "RAM", "8 GB")
                .attribute("SPEC_PHONE", "Storage", "256 GB");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).isEmpty();
        ReleaseDefinition expected = new ReleaseDefinition(
                List.of(new PackageDefinition("PKG_PHONE", 3, "Phone", false, SubscriptionType.DEVICE, List.of(
                        new BundleNode("BND_SPEC", 1, 1, 1, List.of(), List.of(
                                new ProductNode("SPEC_PHONE", ProductSelection.MANDATORY, 1, "'Product Offering'!2:2")),
                                "'Bundle Offering'!2:2"),
                        new BundleNode("BND_PAYMENT", 1, 1, 2,
                                List.of(new BundleNode("BND_INSURANCE", 0, null, 3, List.of(), List.of(
                                        new ProductNode("PO_INS", ProductSelection.OPTIONAL, 1, "'Product Offering'!5:5")),
                                        "'Bundle Offering'!4:4")),
                                List.of(new ProductNode("PO_24", ProductSelection.OPTIONAL, 2, "'Product Offering'!3:3"),
                                        new ProductNode("PO_12", ProductSelection.DEFAULT, 1, "'Product Offering'!4:4")),
                                "'Bundle Offering'!3:3")),
                        "Offering!2:2")),
                Map.of(
                        "BND_INSURANCE", new BundleDefinition("BND_INSURANCE", "Insurance", BundleType.SERVICE),
                        "BND_PAYMENT", new BundleDefinition("BND_PAYMENT", "Payment options", BundleType.PAYMENT),
                        "BND_SPEC", new BundleDefinition("BND_SPEC", "Phone spec", BundleType.SPECIFICATION)),
                Map.of(
                        "PO_12", new ProductDefinition("PO_12", "12 payments", CatalogProductType.PAYMENT, List.of(), List.of()),
                        "PO_24", new ProductDefinition("PO_24", "24 payments", CatalogProductType.PAYMENT, List.of(), List.of()),
                        "PO_INS", new ProductDefinition("PO_INS", "Cover", CatalogProductType.SERVICE, List.of(), List.of()),
                        "SPEC_PHONE", new ProductDefinition("SPEC_PHONE", "Phone", CatalogProductType.SPECIFICATION,
                                List.of(new Attribute("RAM", "8 GB"), new Attribute("Storage", "256 GB")), List.of())),
                Map.of());
        assertThat(result.release()).isEqualTo(expected);
        assertThat(result.release().bundles().keySet()).containsExactly("BND_INSURANCE", "BND_PAYMENT", "BND_SPEC");
        assertThat(result.release().products().keySet()).containsExactly("PO_12", "PO_24", "PO_INS", "SPEC_PHONE");
    }

    @Test
    void twoPackagesSharingABundleGetItsContentsInBothWithTheirOwnTopLevelRules() {
        Rows rows = new Rows().offering("PKG_A").offering("PKG_B")
                .bundle("PKG_A", "BND_SHARED", 1, 1, 1)
                .bundle("PKG_B", "BND_SHARED", 0, null, 5)
                .bundle("BND_SHARED", "BND_CHILD", 0, 2, 2)
                .product("BND_SHARED", "PO_SHARED", 1)
                .product("BND_CHILD", "PO_CHILD", 1);

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).isEmpty();
        BundleNode child = new BundleNode("BND_CHILD", 0, 2, 2, List.of(),
                List.of(new ProductNode("PO_CHILD", ProductSelection.OPTIONAL, 1, "'Product Offering'!3:3")),
                "'Bundle Offering'!4:4");
        List<ProductNode> sharedProducts =
                List.of(new ProductNode("PO_SHARED", ProductSelection.OPTIONAL, 1, "'Product Offering'!2:2"));
        assertThat(result.release().packages()).extracting(PackageDefinition::bundles).containsExactly(
                List.of(new BundleNode("BND_SHARED", 1, 1, 1, List.of(child), sharedProducts, "'Bundle Offering'!2:2")),
                List.of(new BundleNode("BND_SHARED", 0, null, 5, List.of(child), sharedProducts,
                        "'Bundle Offering'!3:3")));
        assertThat(result.release().bundles().keySet()).containsExactly("BND_CHILD", "BND_SHARED");
        assertThat(result.release().products().keySet()).containsExactly("PO_CHILD", "PO_SHARED");
    }

    @Test
    void duplicatePackageIsReportedAtTheSecondRowsPackageIdCell() {
        Rows rows = new Rows().offering("PKG_A", 2, "First", true, SubscriptionType.MOBILE_VOICE).offering("PKG_B")
                .offering("PKG_A", 3, "Second", true, SubscriptionType.MOBILE_VOICE);

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(
                new Violation("DUPLICATE_PACKAGE", "Offering!A4", "package PKG_A is already on row 2"));
        assertThat(result.release().packages()).containsExactly(
                new PackageDefinition("PKG_A", 2, "First", true, SubscriptionType.MOBILE_VOICE, List.of(), "Offering!2:2"),
                new PackageDefinition("PKG_B", 1, "PKG_B", true, SubscriptionType.DEVICE, List.of(), "Offering!3:3"));
    }

    @Test
    void unknownParentIsReportedAtTheParentIdCellAndTheRowIsNotAlsoUnreferenced() {
        Rows rows = new Rows().offering("PKG_A").bundle("PKG_TYPO", "BND_A", 0, null, 1);

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("UNKNOWN_PARENT", "'Bundle Offering'!A2",
                "PKG_TYPO is neither a package in Offering nor a bundle in Bundle Offering"));
        assertThat(result.release().bundles()).isEmpty();
    }

    @Test
    void ambiguousParentIsReportedAtTheParentIdCellAndItsRowIsInNoTree() {
        Rows rows = new Rows().offering("PKG_X")
                .bundle("PKG_X", "BND_TOP", 0, null, 1)
                .bundle("BND_TOP", "PKG_X", 0, null, 1);

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(
                new Violation("AMBIGUOUS_PARENT", "'Bundle Offering'!A2",
                        "PKG_X is both a package in Offering and a bundle in Bundle Offering"),
                new Violation("UNREFERENCED_BUNDLE", "'Bundle Offering'!3:3",
                        "bundle PKG_X is in no package: its parents never lead to a package in Offering"));
        assertThat(result.release().packages().get(0).bundles()).isEmpty();
    }

    @Test
    void unknownBundleIsReportedAtTheProductRowsBundleIdCellAndTheRowIsNotAlsoUnreferenced() {
        Rows rows = new Rows().offering("PKG_A").bundle("PKG_A", "BND_A", 0, null, 1)
                .product("BND_A", "PO_A", 1)
                .product("BND_TYPO", "PO_B", 1);

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("UNKNOWN_BUNDLE", "'Product Offering'!A3",
                "bundle BND_TYPO is in no Bundle Offering row"));
        assertThat(result.release().products().keySet()).containsExactly("PO_A");
    }

    @Test
    void unknownBundleOfAProductsOnlyRowDoesNotMakeItsAttributeRowsUnreferenced() {
        Rows rows = new Rows().offering("PKG_A").bundle("PKG_A", "BND_A", 0, null, 1)
                .product("BND_TYPO", "PO_X", 1)
                .attribute("PO_X", "colour", "red");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("UNKNOWN_BUNDLE", "'Product Offering'!A2",
                "bundle BND_TYPO is in no Bundle Offering row"));
        assertThat(result.release().products()).isEmpty();
    }

    @Test
    void s8CycleUnderAPackageStopsTheWalk() {
        Rows rows = new Rows().offering("PKG_A")
                .bundle("PKG_A", "BND_A", 0, null, 1)
                .bundle("BND_A", "BND_B", 0, null, 1)
                .bundle("BND_B", "BND_A", 0, null, 1);

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("S8", "'Bundle Offering'!4:4",
                "bundles form a cycle in package PKG_A: BND_A > BND_B > BND_A"));
        assertThat(result.release().packages().get(0).bundles()).containsExactly(new BundleNode("BND_A", 0, null, 1,
                List.of(new BundleNode("BND_B", 0, null, 1, List.of(), List.of(), "'Bundle Offering'!3:3")), List.of(),
                "'Bundle Offering'!2:2"));
    }

    @Test
    void bundlesThatAreEachOthersParentOutsideAnyPackageAreUnreferencedBundlesNotS8() {
        Rows rows = new Rows().offering("PKG_A")
                .bundle("BND_B", "BND_A", 0, null, 1)
                .bundle("BND_A", "BND_B", 0, null, 1);

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(
                new Violation("UNREFERENCED_BUNDLE", "'Bundle Offering'!2:2",
                        "bundle BND_A is in no package: its parents never lead to a package in Offering"),
                new Violation("UNREFERENCED_BUNDLE", "'Bundle Offering'!3:3",
                        "bundle BND_B is in no package: its parents never lead to a package in Offering"));
        assertThat(result.release().bundles()).isEmpty();
    }

    @Test
    void duplicateBundleIsReportedAtTheRowNestingItUnderASecondBundleOfThePackage() {
        Rows rows = new Rows().offering("PKG_A")
                .bundle("PKG_A", "BND_X", 0, null, 1)
                .bundle("PKG_A", "BND_Y", 0, null, 2)
                .bundle("BND_X", "BND_C", 0, null, 1)
                .bundle("BND_Y", "BND_C", 0, null, 1);

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("DUPLICATE_BUNDLE", "'Bundle Offering'!5:5",
                "bundle BND_C is already in package PKG_A"));
        assertThat(result.release().packages().get(0).bundles())
                .extracting(BundleNode::bundleId, node -> node.bundles().stream().map(BundleNode::bundleId).toList())
                .containsExactly(tuple("BND_X", List.of("BND_C")), tuple("BND_Y", List.of()));
    }

    @Test
    void duplicateBundleFromNestingSharedByTwoPackagesIsReportedOnlyForThePackageThatHasItTwice() {
        Rows rows = new Rows().offering("PKG_A").offering("PKG_B")
                .bundle("PKG_A", "BND_X", 0, null, 1)
                .bundle("PKG_A", "BND_Y", 0, null, 2)
                .bundle("PKG_B", "BND_Y", 0, null, 1)
                .bundle("BND_X", "BND_C", 0, null, 1)
                .bundle("BND_Y", "BND_C", 0, null, 1);

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("DUPLICATE_BUNDLE", "'Bundle Offering'!6:6",
                "bundle BND_C is already in package PKG_A"));
        assertThat(result.release().packages().get(1).bundles()).containsExactly(new BundleNode("BND_Y", 0, null, 1,
                List.of(new BundleNode("BND_C", 0, null, 1, List.of(), List.of(), "'Bundle Offering'!6:6")), List.of(),
                "'Bundle Offering'!4:4"));
    }

    @Test
    void duplicateProductIsReportedAtItsProductIdCellOncePerPackageThatHasItTwice() {
        Rows rows = new Rows().offering("PKG_A").offering("PKG_B")
                .bundle("PKG_A", "BND_X", 0, null, 1)
                .bundle("PKG_A", "BND_Y", 0, null, 2)
                .bundle("PKG_B", "BND_X", 0, null, 1)
                .bundle("PKG_B", "BND_Y", 0, null, 2)
                .product("BND_X", "PO_P", 1)
                .product("BND_Y", "PO_P", 1);

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(
                new Violation("DUPLICATE_PRODUCT", "'Product Offering'!B3", "product PO_P is already in package PKG_A"),
                new Violation("DUPLICATE_PRODUCT", "'Product Offering'!B3", "product PO_P is already in package PKG_B"));
        assertThat(result.release().packages()).allSatisfy(definition -> assertThat(definition.bundles())
                .extracting(node -> node.products().size()).containsExactly(1, 0));
    }

    @Test
    void unreferencedProductIsReportedAtItsProductOfferingAndProductAttributesRows() {
        Rows rows = new Rows().offering("PKG_A")
                .bundle("PKG_A", "BND_A", 0, null, 1)
                .bundle("BND_LOOSE", "BND_LOOSE", 0, null, 1)
                .product("BND_A", "PO_A", 1)
                .product("BND_LOOSE", "PO_LOOSE", 1)
                .attribute("PO_LOOSE", "colour", "red")
                .attribute("PO_A", "colour", "blue");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(
                new Violation("UNREFERENCED_BUNDLE", "'Bundle Offering'!3:3",
                        "bundle BND_LOOSE is in no package: its parents never lead to a package in Offering"),
                new Violation("UNREFERENCED_PRODUCT", "'Product Offering'!3:3",
                        "product PO_LOOSE is in no package: none of its bundles is in one"),
                new Violation("UNREFERENCED_PRODUCT", "'Product Attributes'!2:2",
                        "product PO_LOOSE is in no package: none of its bundles is in one"));
        assertThat(result.release().bundles().keySet()).containsExactly("BND_A");
        assertThat(result.release().products().keySet()).containsExactly("PO_A");
    }

    @Test
    void aProductUnderBothAReferencedAndAnUnreferencedBundleIsNotUnreferenced() {
        Rows rows = new Rows().offering("PKG_A")
                .bundle("PKG_A", "BND_A", 0, null, 1)
                .bundle("BND_LOOSE", "BND_LOOSE", 0, null, 1)
                .product("BND_LOOSE", "PO_SHARED", 1)
                .product("BND_A", "PO_SHARED", 1)
                .attribute("PO_SHARED", "colour", "red");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("UNREFERENCED_BUNDLE", "'Bundle Offering'!3:3",
                "bundle BND_LOOSE is in no package: its parents never lead to a package in Offering"));
        assertThat(result.release().products()).containsExactly(Map.entry("PO_SHARED",
                new ProductDefinition("PO_SHARED", "PO_SHARED", CatalogProductType.PAYMENT,
                        List.of(new Attribute("colour", "red")), List.of())));
    }

    @Test
    void inconsistentBundleIsReportedAtEachDifferingCellAndTheFirstRowsValuesAreKept() {
        Rows rows = new Rows().offering("PKG_A").offering("PKG_B")
                .bundle("PKG_A", "BND_S", BundleType.SERVICE, "Insurance", 0, null, 1)
                .bundle("PKG_B", "BND_S", BundleType.PAYMENT, "Cover", 0, null, 1)
                .bundle("PKG_B", "BND_T", BundleType.SERVICE, "Extras", 0, null, 2)
                .bundle("PKG_A", "BND_T", BundleType.SERVICE, "Extra", 0, null, 2);

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(
                new Violation("INCONSISTENT_BUNDLE", "'Bundle Offering'!D3",
                        "bundle BND_S has subtype SERVICE on row 2, not PAYMENT"),
                new Violation("INCONSISTENT_BUNDLE", "'Bundle Offering'!E3",
                        "bundle BND_S is named \"Insurance\" on row 2, not \"Cover\""),
                new Violation("INCONSISTENT_BUNDLE", "'Bundle Offering'!E5",
                        "bundle BND_T is named \"Extras\" on row 4, not \"Extra\""));
        assertThat(result.release().bundles().values()).containsExactly(
                new BundleDefinition("BND_S", "Insurance", BundleType.SERVICE),
                new BundleDefinition("BND_T", "Extras", BundleType.SERVICE));
    }

    @Test
    void inconsistentProductIsReportedOnEveryRowReferencedOrNot() {
        Rows rows = new Rows().offering("PKG_A")
                .bundle("PKG_A", "BND_A", 0, null, 1)
                .product("BND_A", "PO_P", CatalogProductType.PAYMENT, "Plan", ProductSelection.OPTIONAL, 1)
                .product("BND_TYPO", "PO_P", CatalogProductType.SERVICE, "Plan", ProductSelection.OPTIONAL, 1);

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(
                new Violation("UNKNOWN_BUNDLE", "'Product Offering'!A3", "bundle BND_TYPO is in no Bundle Offering row"),
                new Violation("INCONSISTENT_PRODUCT", "'Product Offering'!D3",
                        "product PO_P has subtype PAYMENT on row 2, not SERVICE"));
        assertThat(result.release().products().get("PO_P").type()).isEqualTo(CatalogProductType.PAYMENT);
    }

    @Test
    void unknownProductIsReportedAtTheAttributeRowsProductIdCell() {
        Rows rows = new Rows().offering("PKG_A").bundle("PKG_A", "BND_A", 0, null, 1).product("BND_A", "PO_A", 1)
                .attribute("PO_TYPO", "colour", "red");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("UNKNOWN_PRODUCT", "'Product Attributes'!A2",
                "product PO_TYPO is in no Product Offering row"));
        assertThat(result.release().products().get("PO_A").attributes()).isEmpty();
    }

    @Test
    void duplicateAttributeIsReportedAtTheAttributeNameCellEvenWithAnEqualValue() {
        Rows rows = new Rows().offering("PKG_A").bundle("PKG_A", "BND_A", 0, null, 1).product("BND_A", "PO_A", 1)
                .attribute("PO_A", "RAM", "8 GB")
                .attribute("PO_A", "Storage", "256 GB")
                .attribute("PO_A", "RAM", "8 GB");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("DUPLICATE_ATTRIBUTE", "'Product Attributes'!B4",
                "product PO_A already has the attribute RAM"));
        assertThat(result.release().products().get("PO_A").attributes())
                .containsExactly(new Attribute("RAM", "8 GB"), new Attribute("Storage", "256 GB"));
    }

    @Test
    void releaseBundlesAndProductsAreEachListedOnceInBusinessIdOrder() {
        Rows rows = new Rows().offering("PKG_B").offering("PKG_A")
                .bundle("PKG_B", "BND_Z", 0, null, 1)
                .bundle("PKG_A", "BND_M", 0, null, 1)
                .bundle("PKG_A", "BND_Z", 0, null, 2)
                .bundle("BND_Z", "BND_A", 0, null, 2)
                .product("BND_Z", "PO_Z", 1)
                .product("BND_M", "PO_M", 1)
                .product("BND_A", "PO_A", 1);

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).isEmpty();
        assertThat(result.release().bundles().keySet()).containsExactly("BND_A", "BND_M", "BND_Z");
        assertThat(result.release().products().keySet()).containsExactly("PO_A", "PO_M", "PO_Z");
    }

    /**
     * Two PAYMENT products of one bundle: the first has an activation fee and a monthly charge of 24
     * payments with a regular price and a later sale, the second shares the monthly charge. Each
     * product lists its charges in Product Offering Price row order, and each charge is in the release
     * once, in business-ID order.
     */
    @Test
    void paymentProductsWithAnActivationFeeAndASharedMonthlyChargeBuildTheExpectedChargesWithoutViolations() {
        Rows rows = new Rows().offering("PKG_PHONE")
                .bundle("PKG_PHONE", "BND_PAYMENT", BundleType.PAYMENT, "Payment options", 1, 1, 1)
                .product("BND_PAYMENT", "PO_24", CatalogProductType.PAYMENT, "24 payments", ProductSelection.DEFAULT, 1)
                .product("BND_PAYMENT", "PO_24_PROMO", CatalogProductType.PAYMENT, "24 payments, no fee",
                        ProductSelection.OPTIONAL, 2)
                .pricing("CHG_MONTHLY", ChargeType.RECURRING, ChargePeriod.MONTH, 1, 24, null, "3700.00", "INR", null,
                        null)
                .pricing("CHG_MONTHLY", ChargeType.RECURRING, ChargePeriod.MONTH, 1, 24, null, "3300.00", "INR",
                        "2027-04-01T00:00:00Z", "2027-04-15T00:00:00Z")
                .pricing("CHG_ACTIVATION", "499.00", null, null)
                .productPrice("PO_24", "CHG_MONTHLY")
                .productPrice("PO_24", "CHG_ACTIVATION")
                .productPrice("PO_24_PROMO", "CHG_MONTHLY");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).isEmpty();
        ReleaseDefinition expected = new ReleaseDefinition(
                List.of(new PackageDefinition("PKG_PHONE", 1, "PKG_PHONE", true, SubscriptionType.DEVICE, List.of(
                        new BundleNode("BND_PAYMENT", 1, 1, 1, List.of(), List.of(
                                new ProductNode("PO_24", ProductSelection.DEFAULT, 1, "'Product Offering'!2:2"),
                                new ProductNode("PO_24_PROMO", ProductSelection.OPTIONAL, 2, "'Product Offering'!3:3")),
                                "'Bundle Offering'!2:2")),
                        "Offering!2:2")),
                Map.of("BND_PAYMENT", new BundleDefinition("BND_PAYMENT", "Payment options", BundleType.PAYMENT)),
                Map.of(
                        "PO_24", new ProductDefinition("PO_24", "24 payments", CatalogProductType.PAYMENT, List.of(),
                                List.of("CHG_MONTHLY", "CHG_ACTIVATION")),
                        "PO_24_PROMO", new ProductDefinition("PO_24_PROMO", "24 payments, no fee",
                                CatalogProductType.PAYMENT, List.of(), List.of("CHG_MONTHLY"))),
                Map.of(
                        "CHG_ACTIVATION", new ChargeDefinition("CHG_ACTIVATION", ChargeType.ONE_TIME, null, null, null,
                                null, "INR", List.of(new PriceVersion(new BigDecimal("499.00"), null, null,
                                        "Pricing!4:4"))),
                        "CHG_MONTHLY", new ChargeDefinition("CHG_MONTHLY", ChargeType.RECURRING, ChargePeriod.MONTH, 1,
                                24, null, "INR", List.of(
                                        new PriceVersion(new BigDecimal("3700.00"), null, null, "Pricing!2:2"),
                                        new PriceVersion(new BigDecimal("3300.00"),
                                                Instant.parse("2027-04-01T00:00:00Z"),
                                                Instant.parse("2027-04-15T00:00:00Z"), "Pricing!3:3")))));
        assertThat(result.release()).isEqualTo(expected);
        assertThat(result.release().charges().keySet()).containsExactly("CHG_ACTIVATION", "CHG_MONTHLY");
    }

    @Test
    void inconsistentChargeIsReportedAtEachDifferingCellAndTheRowIsNoPriceVersion() {
        Rows rows = onePaymentProduct()
                .pricing("CHG_A", ChargeType.RECURRING, ChargePeriod.MONTH, 1, 24, null, "3700.00", "INR", null, null)
                .pricing("CHG_A", ChargeType.RECURRING, ChargePeriod.MONTH, 1, 12, null, "3500.00", "EUR",
                        "2027-05-01T00:00:00Z", null)
                .productPrice("PO_A", "CHG_A");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(
                new Violation("INCONSISTENT_CHARGE", "Pricing!E3", "charge CHG_A has payment_count 24 on row 2, not 12"),
                new Violation("INCONSISTENT_CHARGE", "Pricing!H3", "charge CHG_A has currency INR on row 2, not EUR"));
        assertThat(result.release().charges().get("CHG_A").versions()).extracting(PriceVersion::source)
                .containsExactly("Pricing!2:2");
    }

    @Test
    void invalidChargeTermsAreReportedAtTheCellOfEachOffendingTermOfTheChargesFirstRow() {
        Rows rows = onePaymentProduct()
                .pricing("CHG_MONTHLY", ChargeType.RECURRING, null, 1, null, null, "299.00", "INR", null, null)
                .pricing("CHG_FEE", ChargeType.ONE_TIME, null, null, 12, null, "499.00", "INR", null, null)
                .productPrice("PO_A", "CHG_MONTHLY")
                .productPrice("PO_A", "CHG_FEE");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(
                new Violation("INVALID_CHARGE_TERMS", "Pricing!C2", "a RECURRING charge needs a period"),
                new Violation("INVALID_CHARGE_TERMS", "Pricing!E3",
                        "only a RECURRING charge has a paymentCount; this charge is ONE_TIME"));
    }

    @Test
    void validFromInThePastIsReportedAtTheValidFromCellAndTheRowIsNoPriceVersion() {
        Rows rows = onePaymentProduct()
                .pricing("CHG_A", "100.00", null, null)
                .pricing("CHG_A", "90.00", "2027-02-28T23:59:59Z", "2027-03-10T00:00:00Z")
                .productPrice("PO_A", "CHG_A");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("VALID_FROM_IN_PAST", "Pricing!I3",
                "validFrom 2027-02-28T23:59:59Z is before the current time 2027-03-01T00:00:00Z;"
                        + " a price version may not start in the past"));
        assertThat(result.release().charges().get("CHG_A").versions()).extracting(PriceVersion::source)
                .containsExactly("Pricing!2:2");
    }

    /** The row with its dates in the wrong order is left out of the overlap check, or it would overlap row 3. */
    @Test
    void validToNotAfterValidFromIsReportedAtTheValidToCellAndTheRowIsNotCheckedForOverlap() {
        Rows rows = onePaymentProduct()
                .pricing("CHG_A", "90.00", "2027-04-10T00:00:00Z", "2027-04-05T00:00:00Z")
                .pricing("CHG_A", "80.00", "2027-04-01T00:00:00Z", "2027-04-20T00:00:00Z")
                .productPrice("PO_A", "CHG_A");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(
                new Violation("VALID_TO_NOT_AFTER_VALID_FROM", "Pricing!J2", "validTo must be after validFrom"));
    }

    @Test
    void priceOverlapOfTwoRegularPricesWithTheSameValidFromIsReportedAtTheLaterRowsValidFromCell() {
        Rows rows = onePaymentProduct()
                .pricing("CHG_A", "100.00", "2027-04-01T00:00:00Z", null)
                .pricing("CHG_B", "100.00", "2027-04-01T00:00:00Z", null)
                .pricing("CHG_A", "110.00", "2027-04-01T00:00:00Z", null)
                .productPrice("PO_A", "CHG_A")
                .productPrice("PO_A", "CHG_B");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("PRICE_OVERLAP", "Pricing!I4",
                "charge CHG_A already has a regular price starting at the same time, on row 2"));
    }

    @Test
    void priceOverlapOfTwoUndatedRegularPricesIsReportedAtTheLaterWholeRow() {
        Rows rows = onePaymentProduct()
                .pricing("CHG_A", "100.00", null, null)
                .pricing("CHG_A", "110.00", null, null)
                .productPrice("PO_A", "CHG_A");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("PRICE_OVERLAP", "Pricing!3:3",
                "charge CHG_A already has a regular price starting at the same time, on row 2"));
    }

    @Test
    void anEmptyValidFromStartsNowSoItIsNotInThePastAndOverlapsARegularPriceDatedNow() {
        Rows rows = onePaymentProduct()
                .pricing("CHG_A", "100.00", "2027-03-01T00:00:00Z", null)
                .pricing("CHG_A", "110.00", null, null)
                .productPrice("PO_A", "CHG_A");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("PRICE_OVERLAP", "Pricing!3:3",
                "charge CHG_A already has a regular price starting at the same time, on row 2"));
    }

    @Test
    void saleOverlapIsReportedAtTheLaterWholeRow() {
        Rows rows = onePaymentProduct()
                .pricing("CHG_A", "100.00", null, null)
                .pricing("CHG_A", "90.00", "2027-04-01T00:00:00Z", "2027-04-10T00:00:00Z")
                .pricing("CHG_A", "80.00", "2027-04-09T00:00:00Z", "2027-04-15T00:00:00Z")
                .productPrice("PO_A", "CHG_A");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("SALE_OVERLAP", "Pricing!4:4",
                "charge CHG_A already has a sale at this time, on row 3"));
    }

    @Test
    void salesThatTouchDoNotOverlapAndASaleMayOverlapARegularPrice() {
        Rows rows = onePaymentProduct()
                .pricing("CHG_A", "100.00", null, null)
                .pricing("CHG_A", "90.00", "2027-04-01T00:00:00Z", "2027-04-10T00:00:00Z")
                .pricing("CHG_A", "80.00", "2027-04-10T00:00:00Z", "2027-04-20T00:00:00Z")
                .productPrice("PO_A", "CHG_A");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).isEmpty();
        assertThat(result.release().charges().get("CHG_A").versions()).hasSize(3);
    }

    /** A charge named only by rows with errors is not also unreferenced: those rows already have errors. */
    @Test
    void unknownProductIsReportedAtTheProductOfferingPriceRowsProductIdCellAndItsChargeIsNotAlsoUnreferenced() {
        Rows rows = onePaymentProduct()
                .pricing("CHG_A", "100.00", null, null)
                .productPrice("PO_TYPO", "CHG_A");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("UNKNOWN_PRODUCT", "'Product Offering Price'!A2",
                "product PO_TYPO is in no Product Offering row"));
        assertThat(result.release().charges()).isEmpty();
    }

    @Test
    void unknownChargeIsReportedAtTheProductOfferingPriceRowsChargeIdCell() {
        Rows rows = onePaymentProduct()
                .pricing("CHG_A", "100.00", null, null)
                .productPrice("PO_A", "CHG_A")
                .productPrice("PO_A", "CHG_TYPO");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("UNKNOWN_CHARGE", "'Product Offering Price'!B3",
                "charge CHG_TYPO is in no Pricing row"));
        assertThat(result.release().products().get("PO_A").chargeIds()).containsExactly("CHG_A");
    }

    @Test
    void aProductOfferingPriceRowWithAnUnknownProductAndAnUnknownChargeReportsBoth() {
        Rows rows = onePaymentProduct().productPrice("PO_TYPO", "CHG_TYPO");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(
                new Violation("UNKNOWN_PRODUCT", "'Product Offering Price'!A2",
                        "product PO_TYPO is in no Product Offering row"),
                new Violation("UNKNOWN_CHARGE", "'Product Offering Price'!B2", "charge CHG_TYPO is in no Pricing row"));
    }

    @Test
    void duplicateChargeIsReportedAtTheSecondRowsChargeIdCell() {
        Rows rows = onePaymentProduct()
                .pricing("CHG_A", "100.00", null, null)
                .productPrice("PO_A", "CHG_A")
                .productPrice("PO_A", "CHG_A");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("DUPLICATE_CHARGE", "'Product Offering Price'!B3",
                "product PO_A already has the charge CHG_A"));
        assertThat(result.release().products().get("PO_A").chargeIds()).containsExactly("CHG_A");
    }

    @Test
    void unreferencedProductIsReportedAtItsProductOfferingPriceRowsAndItsChargeIsLeftOut() {
        Rows rows = new Rows().offering("PKG_A")
                .bundle("PKG_A", "BND_A", 0, null, 1)
                .bundle("BND_LOOSE", "BND_LOOSE", 0, null, 1)
                .product("BND_A", "PO_A", 1)
                .product("BND_LOOSE", "PO_LOOSE", 1)
                .pricing("CHG_A", "100.00", null, null)
                .productPrice("PO_LOOSE", "CHG_A");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(
                new Violation("UNREFERENCED_BUNDLE", "'Bundle Offering'!3:3",
                        "bundle BND_LOOSE is in no package: its parents never lead to a package in Offering"),
                new Violation("UNREFERENCED_PRODUCT", "'Product Offering'!3:3",
                        "product PO_LOOSE is in no package: none of its bundles is in one"),
                new Violation("UNREFERENCED_PRODUCT", "'Product Offering Price'!2:2",
                        "product PO_LOOSE is in no package: none of its bundles is in one"));
        assertThat(result.release().charges()).isEmpty();
    }

    @Test
    void notPaymentProductIsReportedAtTheProductOfferingPriceRowsProductIdCell() {
        Rows rows = new Rows().offering("PKG_A")
                .bundle("PKG_A", "BND_A", 0, null, 1)
                .product("BND_A", "PO_INS", CatalogProductType.SERVICE, "Insurance", ProductSelection.OPTIONAL, 1)
                .pricing("CHG_A", "100.00", null, null)
                .productPrice("PO_INS", "CHG_A");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        assertThat(result.violations()).containsExactly(new Violation("NOT_PAYMENT_PRODUCT",
                "'Product Offering Price'!A2", "only PAYMENT products have prices; PO_INS is SERVICE"));
        assertThat(result.release().products().get("PO_INS").chargeIds()).isEmpty();
        assertThat(result.release().charges()).isEmpty();
    }

    @Test
    void unreferencedChargeIsReportedAtEachOfItsPricingRows() {
        Rows rows = onePaymentProduct()
                .pricing("CHG_UNUSED", "100.00", null, null)
                .pricing("CHG_A", "100.00", null, null)
                .pricing("CHG_UNUSED", "90.00", "2027-04-01T00:00:00Z", "2027-04-10T00:00:00Z")
                .productPrice("PO_A", "CHG_A");

        Result result = WorkbookDefinitions.build(rows.build(), NOW);

        String message = "charge CHG_UNUSED is used by no product: no Product Offering Price row names it";
        assertThat(result.violations()).containsExactly(
                new Violation("UNREFERENCED_CHARGE", "Pricing!2:2", message),
                new Violation("UNREFERENCED_CHARGE", "Pricing!4:4", message));
        assertThat(result.release().charges().keySet()).containsExactly("CHG_A");
    }

    /** One package with one bundle holding the PAYMENT product PO_A. */
    private static Rows onePaymentProduct() {
        return new Rows().offering("PKG_A").bundle("PKG_A", "BND_A", 0, null, 1).product("BND_A", "PO_A", 1);
    }

    private static Instant instant(String value) {
        return value == null ? null : Instant.parse(value);
    }

    /** Builds {@link WorkbookRows} directly; each sheet's rows are numbered from 2, below the header. */
    private static final class Rows {

        private final List<OfferingRow> offerings = new ArrayList<>();
        private final List<BundleOfferingRow> bundles = new ArrayList<>();
        private final List<ProductOfferingRow> products = new ArrayList<>();
        private final List<ProductAttributeRow> attributes = new ArrayList<>();
        private final List<PricingRow> pricing = new ArrayList<>();
        private final List<ProductOfferingPriceRow> productPrices = new ArrayList<>();

        Rows offering(String packageId) {
            return offering(packageId, 1, packageId, true, SubscriptionType.DEVICE);
        }

        Rows offering(String packageId, int version, String name, boolean inSales, SubscriptionType type) {
            offerings.add(new OfferingRow(offerings.size() + 2, packageId, name, version, inSales, type));
            return this;
        }

        Rows bundle(String parentId, String bundleId, int minSelect, Integer maxSelect, int sortOrder) {
            return bundle(parentId, bundleId, BundleType.SERVICE, bundleId, minSelect, maxSelect, sortOrder);
        }

        Rows bundle(String parentId, String bundleId, BundleType type, String name, int minSelect, Integer maxSelect,
                int sortOrder) {
            bundles.add(new BundleOfferingRow(bundles.size() + 2, parentId, bundleId, type, name, minSelect, maxSelect,
                    sortOrder));
            return this;
        }

        Rows product(String bundleId, String productId, int sortOrder) {
            return product(bundleId, productId, CatalogProductType.PAYMENT, productId, ProductSelection.OPTIONAL,
                    sortOrder);
        }

        Rows product(String bundleId, String productId, CatalogProductType type, String name,
                ProductSelection selection, int sortOrder) {
            products.add(new ProductOfferingRow(products.size() + 2, bundleId, productId, type, name, selection,
                    sortOrder));
            return this;
        }

        Rows attribute(String productId, String name, String value) {
            attributes.add(new ProductAttributeRow(attributes.size() + 2, productId, name, value));
            return this;
        }

        /** A ONE_TIME charge's price version in INR; a null date leaves its cell empty. */
        Rows pricing(String chargeId, String amount, String validFrom, String validTo) {
            return pricing(chargeId, ChargeType.ONE_TIME, null, null, null, null, amount, "INR", validFrom, validTo);
        }

        Rows pricing(String chargeId, ChargeType type, ChargePeriod period, Integer periodLength, Integer paymentCount,
                UsageUnit usageUnit, String amount, String currency, String validFrom, String validTo) {
            pricing.add(new PricingRow(pricing.size() + 2, chargeId, type, period, periodLength, paymentCount, usageUnit,
                    new BigDecimal(amount), currency, instant(validFrom), instant(validTo)));
            return this;
        }

        Rows productPrice(String productId, String chargeId) {
            productPrices.add(new ProductOfferingPriceRow(productPrices.size() + 2, productId, chargeId));
            return this;
        }

        WorkbookRows build() {
            return new WorkbookRows(offerings, bundles, products, attributes, pricing, productPrices);
        }
    }
}

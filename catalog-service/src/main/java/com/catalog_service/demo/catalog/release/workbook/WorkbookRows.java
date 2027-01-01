package com.catalog_service.demo.catalog.release.workbook;

import java.util.List;

/** Every data row of a release workbook, typed but not yet checked against any rule. */
public record WorkbookRows(List<OfferingRow> offerings, List<BundleOfferingRow> bundleOfferings,
        List<ProductOfferingRow> productOfferings, List<ProductAttributeRow> productAttributes,
        List<PricingRow> pricing, List<ProductOfferingPriceRow> productOfferingPrices) {
}

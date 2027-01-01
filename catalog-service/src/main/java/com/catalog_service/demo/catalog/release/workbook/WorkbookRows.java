package com.catalog_service.demo.catalog.release.workbook;

import java.util.List;

/** Every data row of a release workbook, typed but not yet checked against any rule. */
public record WorkbookRows(List<PackageRow> packages, List<ProductRow> products, List<AttributeRow> attributes,
        List<PriceRow> prices, List<BundleRow> bundles, List<BundleItemRow> bundleItems) {
}

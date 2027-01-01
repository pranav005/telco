package com.catalog_service.demo.catalog.release;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ReleaseController.class)
class ReleaseControllerTest {

    /** The sheets and headers of docs/catalog-redesign.md, section 15. */
    private static final Map<String, List<String>> DOC_SHEETS = new LinkedHashMap<>();

    static {
        DOC_SHEETS.put("packages", List.of("package_id", "version", "name"));
        DOC_SHEETS.put("products", List.of("product_id", "name", "product_type"));
        DOC_SHEETS.put("attributes", List.of("product_id", "name", "value"));
        DOC_SHEETS.put("prices", List.of("product_id", "charge_type", "amount", "currency", "installments",
                "valid_from", "valid_to"));
        DOC_SHEETS.put("bundles", List.of("package_id", "bundle_id", "parent_bundle_id", "name", "bundle_type",
                "required", "min_select", "max_select", "position"));
        DOC_SHEETS.put("bundle_items", List.of("package_id", "bundle_id", "product_id", "position", "selection"));
    }

    @Autowired
    private MockMvc mockMvc;

    @Test
    void templateIsAnXlsxAttachmentWithTheSixSheetsAndTheirHeaders() throws Exception {
        byte[] body = mockMvc.perform(get("/admin/releases/template"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"release-template.xlsx\""))
                .andReturn().getResponse().getContentAsByteArray();

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(body))) {
            List<String> sheetNames = new ArrayList<>();
            workbook.forEach(sheet -> sheetNames.add(sheet.getSheetName()));
            assertThat(sheetNames).containsExactlyInAnyOrder("instructions", "packages", "products", "attributes",
                    "prices", "bundles", "bundle_items");
            DOC_SHEETS.forEach((name, headers) -> assertThat(headers(workbook.getSheet(name))).as(name)
                    .isEqualTo(headers));
        }
    }

    /** Section 13: Excel must not turn what an admin types into numbers or dates. */
    @Test
    void templateFormatsEveryColumnAsText() throws Exception {
        byte[] body = mockMvc.perform(get("/admin/releases/template"))
                .andReturn().getResponse().getContentAsByteArray();

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(body))) {
            DOC_SHEETS.forEach((name, headers) -> {
                Sheet sheet = workbook.getSheet(name);
                for (int column = 0; column < headers.size(); column++) {
                    assertThat(sheet.getColumnStyle(column).getDataFormatString()).as(name + " column " + column)
                            .isEqualTo("@");
                }
            });
        }
    }

    private static List<String> headers(Sheet sheet) {
        List<String> headers = new ArrayList<>();
        Row row = sheet.getRow(0);
        for (Cell cell : row) {
            headers.add(cell.getStringCellValue());
        }
        return headers;
    }
}

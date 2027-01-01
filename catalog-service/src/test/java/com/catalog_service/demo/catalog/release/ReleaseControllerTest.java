package com.catalog_service.demo.catalog.release;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

import com.catalog_service.demo.catalog.release.workbook.TestWorkbook;

@WebMvcTest(ReleaseController.class)
class ReleaseControllerTest {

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
            assertThat(sheetNames).containsExactly("README", "Offering", "Bundle Offering", "Product Offering",
                    "Product Attributes", "Pricing", "Product Offering Price");
            TestWorkbook.DOC_SHEETS.forEach((name, headers) -> assertThat(headers(workbook.getSheet(name))).as(name)
                    .isEqualTo(headers));
        }
    }

    /** Section 13: Excel must not turn what an admin types into numbers or dates. */
    @Test
    void templateFormatsEveryColumnAsText() throws Exception {
        byte[] body = mockMvc.perform(get("/admin/releases/template"))
                .andReturn().getResponse().getContentAsByteArray();

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(body))) {
            TestWorkbook.DOC_SHEETS.forEach((name, headers) -> {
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

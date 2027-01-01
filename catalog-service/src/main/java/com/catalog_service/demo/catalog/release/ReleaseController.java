package com.catalog_service.demo.catalog.release;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.catalog_service.demo.catalog.release.workbook.WorkbookTemplate;

/** Admin API for releases (docs/catalog-redesign.md, sections 8 and 15). */
@RestController
@RequestMapping("/admin/releases")
public class ReleaseController {

    static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    @GetMapping("/template")
    public ResponseEntity<byte[]> template() {
        ContentDisposition attachment = ContentDisposition.attachment().filename("release-template.xlsx").build();
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION, attachment.toString())
                .body(WorkbookTemplate.build());
    }
}

package com.gymflow.backend.web;

import com.gymflow.backend.domain.MemberStatus;
import com.gymflow.backend.service.CsvService;
import com.gymflow.backend.web.dto.CsvDtos;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/members")
public class CsvController {

    private static final MediaType TEXT_CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final CsvService csvService;

    public CsvController(CsvService csvService) {
        this.csvService = csvService;
    }

    @GetMapping(value = "/import/template", produces = "text/csv")
    public ResponseEntity<byte[]> template() {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"gymflow-member-import-template.csv\"")
                .contentType(TEXT_CSV)
                .body(csvService.importTemplate());
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('OWNER')")
    public CsvDtos.ImportResult importCsv(@RequestPart("file") MultipartFile file) {
        return csvService.importCsv(file);
    }

    @GetMapping(value = "/export", produces = "text/csv")
    public ResponseEntity<byte[]> export(
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "status", required = false) MemberStatus status,
            @RequestParam(name = "archived", defaultValue = "false") Boolean archived) {
        byte[] body = csvService.export(query, status, archived);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + csvService.exportFilename() + "\"")
                .contentType(TEXT_CSV)
                .body(body);
    }
}

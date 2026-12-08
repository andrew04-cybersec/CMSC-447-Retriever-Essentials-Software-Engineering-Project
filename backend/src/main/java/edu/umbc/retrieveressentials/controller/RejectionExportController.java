package edu.umbc.retrieveressentials.controller;

import java.security.Principal;
import java.nio.charset.StandardCharsets;
import edu.umbc.retrieveressentials.service.RejectionExportService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/rejections")
public class RejectionExportController {
    private final RejectionExportService service;
    public RejectionExportController(RejectionExportService service) { this.service = service; }

    @GetMapping("/download")
    public ResponseEntity<byte[]> download(Principal principal) {
        byte[] csv = service.export(principal).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_TYPE, "text/csv; charset=UTF-8")
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"rejected-records.csv\"")
            .header(HttpHeaders.CACHE_CONTROL, "no-store")
            .header("X-Content-Type-Options", "nosniff")
            .body(csv);
    }
}

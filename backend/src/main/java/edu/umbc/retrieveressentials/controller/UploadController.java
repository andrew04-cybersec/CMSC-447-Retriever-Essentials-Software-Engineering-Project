package edu.umbc.retrieveressentials.controller;

import edu.umbc.retrieveressentials.service.CsvUploadService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class UploadController {
    private final CsvUploadService service;
    public UploadController(CsvUploadService service) { this.service = service; }

    @PostMapping(value="/upload", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public Map<String,Object> upload(@RequestParam("file") MultipartFile file, jakarta.servlet.http.HttpServletRequest request) {
        return service.upload(file, Boolean.TRUE.equals(request.getAttribute("allDepartments")) ? null : (Integer)request.getAttribute("accountDepartment"));
    }
}

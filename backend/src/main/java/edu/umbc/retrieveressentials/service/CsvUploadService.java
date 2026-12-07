package edu.umbc.retrieveressentials.service;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Service
public class CsvUploadService {
    private final JdbcTemplate db;
    public CsvUploadService(JdbcTemplate db) { this.db = db; }
    private static final Map<String,String> CATEGORIES = Map.of(
        "pantry visit","Food Assistance", "food distribution","Food Assistance",
        "snap screening","Benefits Screening", "case management","Case Management",
        "emergency aid","Emergency Assistance", "basic needs referral","Referral",
        "housing support","Housing Assistance");

    private static String get(Map<String,String> row, String... keys) {
        for (String key : keys) if (row.containsKey(key)) return row.get(key);
        return null;
    }
    private static String clean(String value) { return value == null || value.isBlank() ? null : value.strip(); }
    private static String safeName(String original) {
        if (original == null) return "uploaded.csv";
        String name = original.replace('\\','/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9._-]", "_");
        return name.length() > 120 ? name.substring(name.length()-120) : name;
    }
    private static void reject(List<Map<String,Object>> errors, long line, String reason) {
        errors.add(Map.of("line", line, "reason", reason));
    }

    @Transactional
    public Map<String,Object> upload(MultipartFile file, Integer allowedDepartment) {
        if (file == null || file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CSV file is required");
        if (file.getSize() > 10 * 1024 * 1024) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "CSV exceeds 10 MB");
        String filename = safeName(file.getOriginalFilename());
        if (!filename.toLowerCase(Locale.ROOT).endsWith(".csv")) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Only .csv files are accepted");
        List<Map<String,Object>> errors = new ArrayList<>();
        int imported = 0, read = 0;
        try (Reader reader = new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8);
             CSVParser parser = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true)
                 .setIgnoreEmptyLines(true).setTrim(true).get().parse(reader)) {
            Map<String,Integer> headers = parser.getHeaderMap();
            if (headers == null || headers.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CSV header required");
            Map<String,String> normalized = new LinkedHashMap<>();
            for (String name : parser.getHeaderNames()) {
                String key = CsvValidation.normalize(name);
                if (key.isEmpty() || normalized.containsKey(key)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Duplicate CSV header");
                normalized.put(key, name);
            }
            String bad = CsvValidation.badHeader(normalized.keySet());
            if (bad != null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Sensitive/ID-like column detected; remove it before upload");
            boolean essentials = normalized.keySet().containsAll(Set.of("date","service_type","unique_visitors"));
            boolean care = normalized.keySet().containsAll(Set.of("date_of_service","case_type","students_served"));
            boolean standard = normalized.keySet().containsAll(Set.of("event_date","service_type","students_served"))
                && (normalized.containsKey("department") || normalized.containsKey("department_code"));
            if (!essentials && !care && !standard) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "CSV headers do not match a supported schema");
            for (CSVRecord record : parser) {
                read++;
                long line = record.getRecordNumber() + 1;
                if (!record.isConsistent()) { reject(errors, line, "Malformed CSV row"); continue; }
                Map<String,String> row = new HashMap<>();
                for (var entry : normalized.entrySet()) row.put(entry.getKey(), record.get(entry.getValue()));
                String pii = CsvValidation.badValue(row);
                if (pii != null) { reject(errors, line, "Sensitive data detected: " + pii); continue; }
                String dept = essentials ? "Retriever Essentials" : care ? "Retriever Care" : clean(get(row,"department","department_code"));
                if ("RE".equalsIgnoreCase(dept)) dept = "Retriever Essentials";
                if ("CARE".equalsIgnoreCase(dept)) dept = "Retriever Care";
                String dateText = get(row,"event_date","date","date_of_service");
                var date = CsvValidation.parseDate(dateText);
                String type = clean(get(row,"service_type","case_type"));
                String category = type == null ? null : CATEGORIES.get(type.toLowerCase(Locale.ROOT));
                if (category == null && standard) category = clean(get(row,"service_category"));
                String students = get(row,"students_served","unique_visitors");
                String items = get(row,"items_distributed");
                String weight = get(row,"weight_lbs","weight_lbs_");
                String cases = get(row,"num_cases","case_count");
                String meals = get(row,"meals_provided");
                if (date == null || type == null || category == null || dept == null ||
                    !CsvValidation.validInt(students) || !CsvValidation.validInt(items) ||
                    !CsvValidation.validInt(cases) || !CsvValidation.validInt(meals)) {
                    reject(errors, line, "Invalid date, service type, department or count"); continue;
                }
                BigDecimal pounds = null;
                try { if (weight != null && !weight.isBlank()) { pounds = new BigDecimal(weight.strip()); if (pounds.signum() < 0 || pounds.compareTo(new BigDecimal("999999999.9")) > 0 || pounds.stripTrailingZeros().scale() > 1) throw new NumberFormatException(); } }
                catch (NumberFormatException e) { reject(errors, line, "Invalid weight"); continue; }
                if (allowedDepartment == null && (essentials || care)) {
                    db.update("INSERT INTO department (name,source_system) VALUES (?,?) ON CONFLICT (name) DO NOTHING",
                        dept, essentials ? "Pantrysoft" : "Retriever Care");
                }
                Integer departmentId;
                try { departmentId = db.queryForObject("SELECT id FROM department WHERE LOWER(name)=LOWER(?)", Integer.class, dept); }
                catch (org.springframework.dao.EmptyResultDataAccessException e) { reject(errors, line, "Unknown department"); continue; }
                if (allowedDepartment != null && !allowedDepartment.equals(departmentId)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Department access denied");
                String site = clean(get(row,"site","location","program"));
                String referral = clean(get(row,"referral_source"));
                // Repeated uploads must not create duplicate events.
                Integer existing = db.queryForObject("""
                    SELECT COUNT(*) FROM service_event WHERE department_id=? AND event_date=?
                    AND site IS NOT DISTINCT FROM ? AND service_type=?
                    AND students_served IS NOT DISTINCT FROM ? AND items_distributed IS NOT DISTINCT FROM ?
                    AND weight_lbs IS NOT DISTINCT FROM ? AND case_count IS NOT DISTINCT FROM ?
                    AND referral_source IS NOT DISTINCT FROM ?
                    AND service_category=? AND meals_provided IS NOT DISTINCT FROM ?
                    """, Integer.class, departmentId, date, site, type,
                    CsvValidation.nonNegativeInt(students), CsvValidation.nonNegativeInt(items), pounds,
                    CsvValidation.nonNegativeInt(cases), referral, category, CsvValidation.nonNegativeInt(meals));
                if (existing != null && existing > 0) { reject(errors, line, "Duplicate event"); continue; }
                db.update("""
                    INSERT INTO service_event (department_id,event_date,site,service_type,service_category,
                        students_served,items_distributed,weight_lbs,case_count,referral_source,source_file,meals_provided)
                    VALUES (?,?,?,?,?,?,?,?,?,?,?,?)
                    """, departmentId, date, site, type, category,
                    CsvValidation.nonNegativeInt(students), CsvValidation.nonNegativeInt(items), pounds,
                    CsvValidation.nonNegativeInt(cases), referral, filename, CsvValidation.nonNegativeInt(meals));
                imported++;
            }
        } catch (ResponseStatusException e) { throw e; }
          catch (IOException | UncheckedIOException | IllegalArgumentException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid CSV format", e); }
        // Persist metadata only. Never persist the raw rejected row or its sensitive values.
        for (Map<String,Object> error : errors) {
            db.update("INSERT INTO import_rejection (source_file,line_number,reason) VALUES (?,?,?)",
                filename, error.get("line"), error.get("reason"));
        }
        return Map.of("status", errors.isEmpty() ? "success" : "partial_success",
            "rows_read", read, "rows_imported", imported, "rows_rejected", errors.size(), "errors", errors);
    }
}

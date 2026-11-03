package edu.umbc.retrieveressentials.controller;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api")
public class MetricsController {
    private final JdbcTemplate db;
    public MetricsController(JdbcTemplate db) { this.db = db; }

    private LocalDate date(String value, LocalDate fallback) {
        if (value == null || value.isBlank()) return fallback;
        try { return LocalDate.parse(value); }
        catch (Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dates must be YYYY-MM-DD"); }
    }

    private LocalDate[] range(String from, String to) {
        LocalDate start = date(from, LocalDate.of(1900, 1, 1));
        LocalDate end = date(to, LocalDate.of(9999, 12, 31));
        if (start.isAfter(end)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "from must not be after to");
        return new LocalDate[]{start, end};
    }

    @GetMapping("/summary")
    public Map<String, Object> summary(@RequestParam(required=false) String from,
                                       @RequestParam(required=false) String to) {
        LocalDate[] dates = range(from, to);
        return db.queryForMap("""
            SELECT COUNT(DISTINCT department_id) AS departments,
                   COUNT(*) AS service_events,
                   COALESCE(SUM(students_served),0) AS students_served,
                   COALESCE(SUM(items_distributed),0) AS items_distributed,
                   COALESCE(SUM(weight_lbs),0) AS pounds_distributed,
                   COALESCE(SUM(case_count),0) AS cases_opened
            FROM service_event WHERE event_date BETWEEN ? AND ?
            """, dates[0], dates[1]);
    }

    @GetMapping("/metrics")
    public List<Map<String,Object>> metrics(@RequestParam(required=false) String from,
                                             @RequestParam(required=false) String to,
                                             @RequestParam(required=false) String department) {
        LocalDate[] dates = range(from, to);
        String sql = """
            SELECT d.name AS department, COUNT(*) AS service_events,
                   COALESCE(SUM(e.students_served),0) AS students_served,
                   COALESCE(SUM(e.items_distributed),0) AS items_distributed,
                   COALESCE(SUM(e.weight_lbs),0) AS pounds_distributed,
                   COALESCE(SUM(e.case_count),0) AS cases_opened
            FROM service_event e JOIN department d ON d.id=e.department_id
            WHERE e.event_date BETWEEN ? AND ?
            """;
        if (department != null && !department.isBlank()) {
            sql += " AND LOWER(d.name) = LOWER(?)";
            sql += " GROUP BY d.name ORDER BY d.name";
            return db.queryForList(sql, dates[0], dates[1], department);
        }
        return db.queryForList(sql + " GROUP BY d.name ORDER BY d.name", dates[0], dates[1]);
    }
}

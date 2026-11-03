package edu.umbc.retrieveressentials.controller;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/events")
public class ServiceEventController {

    private final JdbcTemplate jdbcTemplate;

    public ServiceEventController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping
    public List<Map<String, Object>> getEvents() {
        String sql = """
            SELECT
                e.id,
                e.event_date,
                d.name AS department,
                e.site,
                e.service_type,
                e.service_category,
                e.students_served,
                e.items_distributed,
                e.weight_lbs,
                e.case_count,
                e.referral_source
            FROM service_event e
            JOIN department d ON d.id = e.department_id
            ORDER BY e.event_date, e.id
            """;

        return jdbcTemplate.queryForList(sql);
    }
}
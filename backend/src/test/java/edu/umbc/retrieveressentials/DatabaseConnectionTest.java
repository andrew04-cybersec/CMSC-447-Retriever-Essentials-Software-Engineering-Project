package edu.umbc.retrieveressentials;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
class DatabaseConnectionTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void databaseSupportsBasicReadWrite() {
        String testName = "SCRUM-42 Connection Test";

        jdbcTemplate.update(
            "INSERT INTO department (name, source_system) VALUES (?, ?) " +
            "ON CONFLICT (name) DO UPDATE SET source_system = EXCLUDED.source_system",
            testName,
            "Spring Boot"
        );

        String sourceSystem = jdbcTemplate.queryForObject(
            "SELECT source_system FROM department WHERE name = ?",
            String.class,
            testName
        );

        assertEquals("Spring Boot", sourceSystem);

        jdbcTemplate.update(
            "DELETE FROM department WHERE name = ?",
            testName
        );
    }
}

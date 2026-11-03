package edu.umbc.retrieveressentials;

import edu.umbc.retrieveressentials.service.CsvValidation;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CsvValidationTest {
    @Test void rejectsSensitiveHeaders() {
        assertNotNull(CsvValidation.badHeader(List.of("event_date", "Student ID")));
        assertNotNull(CsvValidation.badHeader(List.of("Campus_ID")));
        assertNull(CsvValidation.badHeader(List.of("event_date", "service_type", "students_served")));
    }
    @Test void rejectsSensitiveValues() {
        assertNotNull(CsvValidation.badValue(Map.of("site", "student@example.edu")));
        assertNotNull(CsvValidation.badValue(Map.of("site", "123-45-6789")));
        assertNotNull(CsvValidation.badValue(Map.of("site", "410-555-1212")));
        assertNotNull(CsvValidation.badValue(Map.of("site", "123456789")));
        assertNull(CsvValidation.badValue(Map.of("site", "Commons Pop-Up", "students_served", "27")));
    }
    @Test void checksDatesAndCounts() {
        assertNotNull(CsvValidation.parseDate("2025-09-01"));
        assertNotNull(CsvValidation.parseDate("9/1/2025"));
        assertNull(CsvValidation.parseDate("not a date"));
        assertFalse(CsvValidation.validInt("-1"));
        assertFalse(CsvValidation.validInt("abc"));
        assertTrue(CsvValidation.validInt("27"));
    }
}

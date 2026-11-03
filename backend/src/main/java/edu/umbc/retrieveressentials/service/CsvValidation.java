package edu.umbc.retrieveressentials.service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.regex.Pattern;

public final class CsvValidation {
    private CsvValidation() {}
    private static final Pattern EMAIL = Pattern.compile("(?i)\\b[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}\\b");
    private static final Pattern SSN = Pattern.compile("\\b\\d{3}-\\d{2}-\\d{4}\\b");
    private static final Pattern PHONE = Pattern.compile("\\b(?:\\+?1[-. ]?)?\\(?\\d{3}\\)?[-. ]?\\d{3}[-. ]?\\d{4}\\b");
    private static final Pattern LONG_ID = Pattern.compile("^\\d{7,12}$");
    private static final Set<String> BAD_HEADERS = Set.of("ssn","social_security","student_id","campus_id","student_name","first_name","last_name","full_name","email","phone","mobile","address","date_of_birth","dob","netid","net_id","username","student_number","id_number");
    public static String normalize(String name) {
        return name == null ? "" : name.strip().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "");
    }
    public static String badHeader(Collection<String> headers) {
        for (String header : headers) {
            String h = normalize(header);
            for (String token : BAD_HEADERS) if (h.equals(token) || h.startsWith(token + "_") || h.endsWith("_" + token)) return h;
        }
        return null;
    }
    public static String badValue(Map<String,String> row) {
        for (var entry : row.entrySet()) {
            String value = entry.getValue() == null ? "" : entry.getValue().strip();
            if (EMAIL.matcher(value).find()) return "email-like value";
            if (SSN.matcher(value).find()) return "SSN-like value";
            if (PHONE.matcher(value).find()) return "phone-like value";
            if (LONG_ID.matcher(value).matches()) return "ID-like value";
        }
        return null;
    }
    public static LocalDate parseDate(String raw) {
        if (raw == null) return null;
        for (String pattern : List.of("uuuu-MM-dd", "M/d/uuuu", "M-d-uuuu", "uuuu/M/d")) {
            try { return LocalDate.parse(raw.strip(), DateTimeFormatter.ofPattern(pattern).withResolverStyle(java.time.format.ResolverStyle.STRICT)); }
            catch (DateTimeParseException ignored) { }
        }
        return null;
    }
    public static Integer nonNegativeInt(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try { int value = Integer.parseInt(raw.strip()); return value < 0 ? null : value; }
        catch (NumberFormatException e) { return null; }
    }
    public static boolean validInt(String raw) { return raw == null || raw.isBlank() || nonNegativeInt(raw) != null; }
}

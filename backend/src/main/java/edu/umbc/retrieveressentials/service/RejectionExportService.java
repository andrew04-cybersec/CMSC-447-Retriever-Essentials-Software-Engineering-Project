package edu.umbc.retrieveressentials.service;

import java.io.IOException;
import java.io.StringWriter;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RejectionExportService {
    private final JdbcTemplate db;
    public RejectionExportService(JdbcTemplate db) { this.db = db; }

    public String export(Principal principal) {
        String username = principal == null ? null : principal.getName();
        List<Map<String,Object>> accounts = username == null ? List.of() : db.queryForList("""
            SELECT u.id, u.is_active, r.role_key, r.can_view_imports
            FROM user_account u JOIN user_role r ON r.id=u.role_id
            WHERE u.username=?
            """, username);
        Map<String,Object> account = accounts.isEmpty() ? Map.of() : accounts.get(0);
        Object userId = account.get("id");
        // Legacy rejection rows have no ownership information. Never expose them to department staff.
        boolean allowed = Boolean.TRUE.equals(account.get("is_active"))
            && Boolean.TRUE.equals(account.get("can_view_imports"))
            && List.of("administrator", "auditor").contains(String.valueOf(account.get("role_key")));
        if (!allowed) {
            audit(userId, "denied");
            throw new ResponseStatusException(principal == null ? HttpStatus.UNAUTHORIZED : HttpStatus.FORBIDDEN);
        }
        String csv;
        try (StringWriter writer = new StringWriter();
             CSVPrinter printer = new CSVPrinter(writer, CSVFormat.DEFAULT.builder()
                 .setHeader("rejection_id", "line_number", "reason", "rejected_at").get())) {
            for (Map<String,Object> row : db.queryForList("""
                SELECT id, line_number, reason, rejected_at FROM import_rejection ORDER BY id
                """)) {
                printer.printRecord(row.get("id"), row.get("line_number"), safeCell(row.get("reason")), row.get("rejected_at"));
            }
            printer.flush();
            csv = writer.toString();
        } catch (IOException | RuntimeException e) {
            audit(userId, "error");
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Unable to export rejection records", e);
        }
        audit(userId, "allowed");
        return csv;
    }

    private static String safeCell(Object value) {
        String s = value == null ? "" : value.toString();
        return s.matches("(?s)^[\\s]*[=+@-].*") || s.startsWith("\t") || s.startsWith("\r") || s.startsWith("\n") ? "'" + s : s;
    }

    private void audit(Object userId, String outcome) {
        db.update("""
            INSERT INTO audit_log (user_id, action_type, resource, outcome)
            VALUES (?, 'download_rejections', '/api/rejections/download', ?)
            """, userId, outcome);
    }
}

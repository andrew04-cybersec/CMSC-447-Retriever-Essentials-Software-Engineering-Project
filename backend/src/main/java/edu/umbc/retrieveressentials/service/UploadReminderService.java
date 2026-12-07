package edu.umbc.retrieveressentials.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import java.util.Map;

@Service
public class UploadReminderService {
    private final JdbcTemplate db;
    private final ProjectMailService mail;
    public UploadReminderService(JdbcTemplate db, ProjectMailService mail) { this.db=db; this.mail=mail; }
    @Scheduled(cron="${REMINDER_CRON:0 0 9 * * MON-FRI}",zone="America/New_York")
    public void scheduled() { if(mail.configured()) sendDue(); }
    public Map<String,Object> sendDue() {
        if(!mail.configured()) return Map.of("status","not configured","sent",0,"failed",0);
        int sent=0, failed=0;
        var rows=db.queryForList("""
            SELECT d.id AS dept_id,d.name,u.id AS user_id,u.username
            FROM department d JOIN user_account u ON u.department_id=d.id
            JOIN user_role r ON r.id=u.role_id
            WHERE u.is_active AND r.can_upload_data
            AND NOT EXISTS (SELECT 1 FROM service_event e WHERE e.department_id=d.id AND e.loaded_at >= CURRENT_TIMESTAMP - interval '7 days')
            """);
        for(var row:rows) {
            Object dept=row.get("dept_id"), user=row.get("user_id");
            String address;
            try { address=InvitationService.email((String)row.get("username")); } catch(RuntimeException e) { failed++; continue; }
            int claimed=db.update("INSERT INTO upload_reminder_delivery VALUES (?,?,(now() AT TIME ZONE 'America/New_York')::date) ON CONFLICT DO NOTHING",dept,user);
            if(claimed==0) continue;
            try { mail.send(address,"UMBC dashboard upload reminder","Please upload current service data for "+row.get("name")+"."); sent++; }
            catch(RuntimeException e) { failed++; db.update("DELETE FROM upload_reminder_delivery WHERE department_id=? AND recipient_id=? AND reminder_day=(now() AT TIME ZONE 'America/New_York')::date",dept,user); }
        }
        db.update("INSERT INTO audit_log(action_type,resource,outcome,details) VALUES ('REMINDERS_SENT','upload_reminders',?,?)",failed==0?"allowed":"error","sent="+sent+", failed="+failed);
        return Map.of("status","complete","checked",rows.size(),"sent",sent,"failed",failed);
    }
}

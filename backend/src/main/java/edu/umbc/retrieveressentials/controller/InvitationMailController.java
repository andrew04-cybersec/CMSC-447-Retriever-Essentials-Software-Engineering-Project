package edu.umbc.retrieveressentials.controller;

import edu.umbc.retrieveressentials.service.InvitationService;
import edu.umbc.retrieveressentials.service.UploadReminderService;
import java.security.Principal;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class InvitationMailController {
    private final InvitationService invites;
    private final UploadReminderService reminders;
    private final JdbcTemplate db;
    public InvitationMailController(InvitationService invites, UploadReminderService reminders, JdbcTemplate db) { this.invites=invites; this.reminders=reminders; this.db=db; }
    public record InviteRequest(String email,String role,Integer departmentId) {}
    @PostMapping("/api/admin/invites")
    public Map<String,Object> invite(Principal principal,@RequestBody InviteRequest request) {
        return invites.invite(principal==null?null:principal.getName(),request.email(),request.role(),request.departmentId());
    }
    @GetMapping("/api/auth/invite")
    public Map<String,Object> inspect(@RequestParam String token) { return invites.inspect(token); }
    @PostMapping("/api/admin/reminders/send")
    public Map<String,Object> remind(Principal principal) {
        if(principal==null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        if(!Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM user_account u JOIN user_role r ON r.id=u.role_id WHERE u.username=? AND u.is_active AND r.can_manage_users)",Boolean.class,principal.getName()))) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        return reminders.sendDue();
    }
}

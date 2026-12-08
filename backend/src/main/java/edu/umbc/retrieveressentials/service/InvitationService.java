package edu.umbc.retrieveressentials.service;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class InvitationService {
    private final JdbcTemplate db;
    private final ProjectMailService mail;
    private final String appUrl;
    private final SecureRandom random = new SecureRandom();
    public InvitationService(JdbcTemplate db, ProjectMailService mail, @Value("${APP_PUBLIC_URL:}") String appUrl) {
        this.db=db; this.mail=mail; this.appUrl=appUrl;
    }
    public static String email(String input) {
        String value=input == null ? "" : input.trim().toLowerCase(Locale.ROOT);
        if (!value.matches("[a-z0-9][a-z0-9._+-]{0,63}@umbc\\.edu"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"A valid UMBC email is required");
        return value;
    }
    private static String hash(String token) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    @Transactional
    public Map<String,Object> invite(String username, String address, String role, Integer department) {
        String email=email(address);
        if (username == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        var admins=db.queryForList("SELECT u.id FROM user_account u JOIN user_role r ON r.id=u.role_id WHERE u.username=? AND u.is_active AND r.can_manage_users",username);
        if (admins.isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        if (!mail.configured() || !appUrl.startsWith("https://")) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Secure mail configuration required");
        var roles=db.queryForList("SELECT id FROM user_role WHERE role_key=?",role);
        if (roles.isEmpty() || ("department_staff".equals(role) && department==null)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid role or department");
        if (department!=null && Boolean.FALSE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM department WHERE id=?)",Boolean.class,department))) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unknown department");
        byte[] bytes=new byte[32]; random.nextBytes(bytes);
        String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Object admin=admins.get(0).get("id");
        db.update("UPDATE account_invitation SET revoked_at=now() WHERE email=? AND consumed_at IS NULL AND revoked_at IS NULL",email);
        db.update("INSERT INTO account_invitation(email,role_id,department_id,invited_by,token_hash,expires_at) VALUES (?,?,?,?,?,now()+interval '24 hours')",email,roles.get(0).get("id"),department,admin,hash(token));
        try { mail.send(email,"UMBC dashboard invitation","Open this single-use invitation within 24 hours: "+appUrl.replaceAll("/+$", "")+"/#invite="+token); }
        catch (RuntimeException e) { throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Invitation email could not be sent"); }
        db.update("INSERT INTO audit_log(user_id,action_type,resource,outcome) VALUES (?,'invite_email','account_invitation','allowed')",admin);
        return Map.of("email",email,"status","sent");
    }
    public Map<String,Object> inspect(String token) {
        var rows=db.queryForList("SELECT i.email,r.role_key AS role FROM account_invitation i JOIN user_role r ON r.id=i.role_id WHERE token_hash=? AND consumed_at IS NULL AND revoked_at IS NULL AND expires_at>now()",hash(token));
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid or expired invitation");
        return rows.get(0);
    }
    // Call within the account activation transaction in the authentication layer.
    @Transactional
    public Map<String,Object> consume(String token) {
        var rows=db.queryForList("UPDATE account_invitation SET consumed_at=now() WHERE token_hash=? AND consumed_at IS NULL AND revoked_at IS NULL AND expires_at>now() RETURNING email,role_id,department_id",hash(token));
        if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid or expired invitation");
        return rows.get(0);
    }
}

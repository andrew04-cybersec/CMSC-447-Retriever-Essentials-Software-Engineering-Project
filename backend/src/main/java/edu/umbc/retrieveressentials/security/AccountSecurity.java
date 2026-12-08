package edu.umbc.retrieveressentials.security;
import java.security.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;
import edu.umbc.retrieveressentials.service.InvitationService;

@Service
public class AccountSecurity {
 private final JdbcTemplate db;
 private final InvitationService invites;
 private final SecureRandom random = new SecureRandom();
 public AccountSecurity(JdbcTemplate db, InvitationService invites) { this.db=db; this.invites=invites; }
 public static String digest(String token) { try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8))); } catch(GeneralSecurityException e){throw new IllegalStateException(e);} }
 private byte[] derive(String password, byte[] salt) { PBEKeySpec spec=new PBEKeySpec(password.toCharArray(),salt,600000,256); try {return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();} catch(GeneralSecurityException e){throw new IllegalStateException(e);} finally {spec.clearPassword();} }
 public String passwordHash(String password) { if(password==null || password.length()<12 || password.length()>128) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Password must contain 12 to 128 characters"); byte[] salt=new byte[16]; random.nextBytes(salt); return HexFormat.of().formatHex(salt)+":"+HexFormat.of().formatHex(derive(password,salt)); }
 private boolean matches(String password,String stored) { if(password==null || password.length()>128 || stored==null)return false; try {String[] parts=stored.split(":"); return MessageDigest.isEqual(HexFormat.of().parseHex(parts[1]),derive(password,HexFormat.of().parseHex(parts[0])));} catch(RuntimeException e){return false;} }
 @Transactional public void activate(String token,String name,String password) { if(token==null || token.length()!=43 || name==null || name.isBlank() || name.length()>120)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid account details"); String hash=passwordHash(password); var invite=invites.consume(token); int n=db.update("INSERT INTO user_account(username,display_name,role_id,department_id,password_hash) VALUES (?,?,?,?,?) ON CONFLICT(username) DO NOTHING",invite.get("email"),name.strip(),invite.get("role_id"),invite.get("department_id"),hash); if(n!=1)throw new ResponseStatusException(HttpStatus.CONFLICT,"Account already exists"); }
 public Map<String,Object> login(String email,String password) { String username=InvitationService.email(email); var rows=db.queryForList("SELECT u.*,d.name AS department_name,r.can_export_reports,r.role_key,r.can_view_dashboard,r.can_upload_data,r.can_view_audit_log,r.can_manage_users FROM user_account u JOIN user_role r ON r.id=u.role_id LEFT JOIN department d ON d.id=u.department_id WHERE u.username=? AND u.is_active",username); if(rows.isEmpty() || !matches(password,(String)rows.get(0).get("password_hash"))) {db.update("INSERT INTO audit_log(action_type,outcome) VALUES ('login','denied')"); throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid credentials");} var u=rows.get(0); byte[] bytes=new byte[32]; random.nextBytes(bytes); String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); db.update("INSERT INTO account_session(token_hash,user_id,expires_at) VALUES (?,?,now()+interval '8 hours')",digest(token),u.get("id")); db.update("UPDATE user_account SET last_active_at=now() WHERE id=?",u.get("id")); db.update("INSERT INTO audit_log(user_id,action_type,outcome) VALUES (?,'login','allowed')",u.get("id")); String role=switch(u.get("role_key").toString()){case "administrator"->"ADMIN";case "department_staff"->"OPERATIONS";case "auditor"->"AUDITOR";default->"EXECUTIVE";}; return Map.of("token",token,"email",username,"displayName",u.get("display_name"),"role",role,"jobTitle","","departmentCode", departmentCode(u.get("department_name")), "permissions",Map.of("viewDashboard",u.get("can_view_dashboard"),"uploadData",u.get("can_upload_data"),"viewAuditLog",u.get("can_view_audit_log"),"manageUsers",u.get("can_manage_users"),"exportBriefing",u.get("can_export_reports"))); }
 public Map<String,Object> session(String token) { if(token==null || !token.matches("[A-Za-z0-9_-]{43}"))return Map.of(); var rows=db.queryForList("SELECT r.*,u.id AS id,u.username,u.department_id FROM account_session s JOIN user_account u ON u.id=s.user_id JOIN user_role r ON r.id=u.role_id WHERE s.token_hash=? AND s.expires_at>now() AND u.is_active",digest(token)); return rows.isEmpty()?Map.of():rows.get(0); }
 public static String departmentCode(Object name){return name==null?"":name.toString().equalsIgnoreCase("Retriever Essentials")?"RE":name.toString().equalsIgnoreCase("Retriever Care")?"CARE":name.toString();}
 public void logout(String token){if(token!=null)db.update("DELETE FROM account_session WHERE token_hash=?",digest(token));}
}

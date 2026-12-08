package edu.umbc.retrieveressentials.security;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.security.Principal;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.jdbc.core.JdbcTemplate;
@Component
public class ApiAccessFilter extends OncePerRequestFilter {
 private final AccountSecurity auth; private final JdbcTemplate db;
 public ApiAccessFilter(AccountSecurity auth,JdbcTemplate db){this.auth=auth;this.db=db;}
 public static String token(HttpServletRequest req){String h=req.getHeader("Authorization");return h!=null && h.startsWith("Bearer ")?h.substring(7):null;}
 private boolean has(Map<String,Object> u,String key){return Boolean.TRUE.equals(u.get(key));}
 @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)throws ServletException,IOException {
 String path=req.getRequestURI().substring(req.getContextPath().length()), method=req.getMethod();
 if(!path.startsWith("/api/") || (method.equals("POST") && (path.equals("/api/auth/login") || path.equals("/api/auth/accept-invite"))) || (method.equals("GET") && path.equals("/api/auth/invite"))){chain.doFilter(req,res);return;}
 res.setHeader("Cache-Control","no-store"); var u=auth.session(token(req)); boolean allowed=false;
 if(!u.isEmpty()) { allowed=switch(path){case "/api/departments" -> method.equals("GET");case "/api/audit-log" -> method.equals("GET") && has(u,"can_view_audit_log");case "/api/audit/export" -> method.equals("POST") && has(u,"can_export_reports");case "/api/auth/logout" -> method.equals("POST");case "/api/metrics/table" -> method.equals("GET") && has(u,"can_view_dashboard") && has(u,"can_view_all_depts") && (!"csv".equals(req.getParameter("format")) || has(u,"can_export_reports"));case "/api/summary","/api/metrics","/api/metrics/breakdown","/api/events" -> method.equals("GET") && has(u,"can_view_dashboard") && has(u,"can_view_all_depts");case "/api/upload" -> method.equals("POST") && has(u,"can_upload_data") && (has(u,"can_view_all_depts") || u.get("department_id")!=null);case "/api/rejections/download" -> method.equals("GET") && has(u,"can_view_imports") && (has(u,"can_view_all_depts") || has(u,"can_view_audit_log"));case "/api/admin/invites","/api/admin/reminders/send" -> method.equals("POST") && has(u,"can_manage_users");default -> false;}; }
 if(!allowed){db.update("INSERT INTO audit_log(user_id,action_type,outcome) VALUES (?,'api_access','denied')",u.get("id"));res.setStatus(u.isEmpty()?401:403);res.setContentType("application/json");res.getWriter().write(u.isEmpty()?"{\"message\":\"Authentication required\"}":"{\"message\":\"Access denied\"}");return;}
 String username=(String)u.get("username"); req.setAttribute("accountId",u.get("id")); req.setAttribute("accountDepartment",u.get("department_id"));req.setAttribute("allDepartments",has(u,"can_view_all_depts"));chain.doFilter(new HttpServletRequestWrapper(req){@Override public Principal getUserPrincipal(){return ()->username;} @Override public String getRemoteUser(){return username;}},res);
 }
}

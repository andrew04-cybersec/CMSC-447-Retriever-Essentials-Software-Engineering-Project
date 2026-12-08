package edu.umbc.retrieveressentials.controller;
import edu.umbc.retrieveressentials.security.AccountSecurity;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
@RestController
public class IntegrationController {
 private final JdbcTemplate db;
 public IntegrationController(JdbcTemplate db){this.db=db;}
 @GetMapping("/api/departments") public List<Map<String,Object>> departments(HttpServletRequest req){
  var rows=Boolean.TRUE.equals(req.getAttribute("allDepartments"))?db.queryForList("SELECT id,name,source_system FROM department ORDER BY name"):db.queryForList("SELECT id,name,source_system FROM department WHERE id=?",req.getAttribute("accountDepartment"));
  List<Map<String,Object>> result=new ArrayList<>();
  for(var row:rows)result.add(Map.of("code",AccountSecurity.departmentCode(row.get("name")),"name",row.get("name"),"sourceSystems",List.of(Map.of("sourceSystemId",row.get("id"),"name",Objects.toString(row.get("source_system"),"CSV")))));
  return result;
 }
 @GetMapping("/api/audit-log") public Map<String,Object> audit(@RequestParam(required=false) @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate from,@RequestParam(required=false) @org.springframework.format.annotation.DateTimeFormat(iso=org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate to,@RequestParam(defaultValue="100") int size){
  var start=from==null?java.time.LocalDate.of(1900,1,1):from; var end=to==null?java.time.LocalDate.of(9999,12,31):to;
  if(start.isAfter(end))throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.BAD_REQUEST,"Invalid date range");
  return Map.of("items",db.queryForList("SELECT to_char(a.log_timestamp,'YYYY-MM-DD\"T\"HH24:MI:SS') AS \"createdAt\",u.username AS user,a.action_type AS \"actionType\",a.outcome AS \"complianceStatus\",a.details FROM audit_log a LEFT JOIN user_account u ON u.id=a.user_id WHERE a.log_timestamp>=? AND a.log_timestamp<? ORDER BY a.log_timestamp DESC LIMIT ?",start,end.plusDays(1),Math.max(1,Math.min(size,500))));
 }
 @PostMapping("/api/audit/export") public Map<String,String> export(HttpServletRequest req){db.update("INSERT INTO audit_log(user_id,action_type,outcome) VALUES (?,'briefing_export','allowed')",req.getAttribute("accountId"));return Map.of("status","logged");}
}

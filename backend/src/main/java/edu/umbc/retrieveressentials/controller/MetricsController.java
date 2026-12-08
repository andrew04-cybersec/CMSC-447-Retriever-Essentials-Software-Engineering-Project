package edu.umbc.retrieveressentials.controller;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api")
public class MetricsController {
    private final JdbcTemplate db;
    public MetricsController(JdbcTemplate db) { this.db = db; }
    private static final String BASE = " FROM service_event e JOIN department d ON d.id=e.department_id WHERE e.event_date BETWEEN ? AND ?";
    private static final String TOTALS = "COUNT(*) AS service_events, COALESCE(SUM(e.students_served),0) AS students_served, COALESCE(SUM(e.items_distributed),0) AS items_distributed, COALESCE(SUM(e.weight_lbs),0) AS pounds_distributed, COALESCE(SUM(e.case_count),0) AS cases_opened, SUM(e.meals_provided) AS meals";
    private record Filter(String sql, Object[] args) {}
    private LocalDate date(String value, LocalDate fallback) {
        if (value == null || value.isBlank()) return fallback;
        try { return LocalDate.parse(value); }
        catch (java.time.DateTimeException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dates must be YYYY-MM-DD"); }
    }
    private Filter filter(String from, String to, String department, String site) {
        LocalDate start = date(from, LocalDate.of(1900,1,1)), end = date(to, LocalDate.of(9999,12,31));
        if (start.isAfter(end) || start.getYear()<1 || end.getYear()>9999) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid date range");
        String sql = BASE;
        List<Object> args = new ArrayList<>(List.of(start,end));
        if (department != null && !department.isBlank()) {
            String name = switch(department.strip().toUpperCase(Locale.ROOT)) { case "RE" -> "Retriever Essentials"; case "CARE" -> "Retriever CARE"; default -> department.strip(); };
            sql += " AND LOWER(d.name)=LOWER(?)"; args.add(name);
        }
        if (site != null && !site.isBlank()) { sql += " AND LOWER(e.site)=LOWER(?)"; args.add(site.strip()); }
        return new Filter(sql,args.toArray());
    }
    private String bucket(String groupBy) {
        String unit = switch(groupBy) { case "day","week","month","year" -> groupBy; default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid grouping"); };
        return "date_trunc('"+unit+"',e.event_date)::date";
    }
    private Map<String,Object> totals(Filter f) {
        Map<String,Object> m = new LinkedHashMap<>(db.queryForMap("SELECT COUNT(DISTINCT e.department_id) AS departments,"+TOTALS+f.sql(),f.args()));
        m.put("studentsServed",m.get("students_served")); m.put("pounds",m.get("pounds_distributed"));
        // Only reported case counts are available; do not infer visits from aggregate row counts.
        m.put("visits",m.get("cases_opened"));
        return m;
    }
    @GetMapping("/summary")
    public Map<String,Object> summary(@RequestParam(required=false) String from,@RequestParam(required=false) String to,@RequestParam(required=false) String department,@RequestParam(required=false) String site) {
        return totals(filter(from,to,department,site));
    }
    @GetMapping("/metrics")
    public Object metrics(@RequestParam(required=false) String from,@RequestParam(required=false) String to,@RequestParam(required=false) String department,@RequestParam(required=false) String site,@RequestParam(required=false) String groupBy) {
        Filter f=filter(from,to,department,site);
        if(groupBy==null) return db.queryForList("SELECT d.name AS department,"+TOTALS+f.sql()+" GROUP BY d.name ORDER BY d.name",f.args());
        String b=bucket(groupBy);
        var series=db.queryForList("SELECT "+b+" AS label, COALESCE(SUM(e.case_count),0) AS visits, COALESCE(SUM(e.students_served),0) AS students"+f.sql()+" GROUP BY 1 ORDER BY 1",f.args());
        var mix=db.queryForList("SELECT e.service_category AS name, COUNT(*) AS total"+f.sql()+" GROUP BY 1 ORDER BY 1",f.args());
        var comparison=db.queryForList("SELECT d.name AS name, COALESCE(SUM(e.case_count),0) AS visits, COALESCE(SUM(e.students_served),0) AS students"+f.sql()+" GROUP BY 1 ORDER BY 1",f.args());
        return Map.of("series",series,"serviceMix",mix,"departmentComparison",comparison);
    }
    @GetMapping("/metrics/table")
    public Object table(@RequestParam(required=false) String from,@RequestParam(required=false) String to,@RequestParam(required=false) String department,@RequestParam(required=false) String site,@RequestParam(defaultValue="month") String groupBy,@RequestParam(required=false) String format, jakarta.servlet.http.HttpServletRequest request) throws java.io.IOException {
        if(format!=null && !Set.of("json","csv").contains(format)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid format");
        Filter f=filter(from,to,department,site);
        var rows=db.queryForList("SELECT "+bucket(groupBy)+" AS period,d.name AS department,e.service_type AS \"serviceType\", COALESCE(SUM(e.case_count),0) AS visits, COALESCE(SUM(e.students_served),0) AS \"studentsServed\", COALESCE(SUM(e.weight_lbs),0) AS pounds,SUM(e.meals_provided) AS meals"+f.sql()+" GROUP BY 1,2,3 ORDER BY 1,2,3",f.args());
        var total=totals(f); total.put("period","Total"); total.put("department",""); total.put("serviceType","");
        if("csv".equals(format)){
            var out=new java.io.StringWriter();
            try(var csv=new org.apache.commons.csv.CSVPrinter(out,org.apache.commons.csv.CSVFormat.DEFAULT)){
                csv.printRecord("Period","Department","Service type","Reported cases","Students served","Pounds","Meals");
                for(var row:rows){var cells=new ArrayList<Object>(); for(String key:List.of("period","department","serviceType","visits","studentsServed","pounds","meals")){Object v=row.get(key); if(v instanceof String s && (s.stripLeading().matches("(?s)^[=+@-].*") || s.startsWith("\t") || s.startsWith("\r") || s.startsWith("\n")))v="'"+s; cells.add(v);} csv.printRecord(cells);}
            }
            db.update("INSERT INTO audit_log(user_id,action_type,outcome) VALUES (?,'dashboard_csv','allowed')",request.getAttribute("accountId"));
            return org.springframework.http.ResponseEntity.ok().header("Content-Disposition","attachment; filename=dashboard.csv").contentType(org.springframework.http.MediaType.parseMediaType("text/csv;charset=UTF-8")).body(out.toString());
        }
        return Map.of("rows",rows,"totals",total);
    }
    @GetMapping("/metrics/breakdown")
    public List<Map<String,Object>> breakdown(@RequestParam(required=false) String from,@RequestParam(required=false) String to,@RequestParam(required=false) String department,@RequestParam(required=false) String site,@RequestParam String by) {
        filter(from,to,department,site);
        if(!Set.of("studentLevel","residency","international","firstGen","transfer").contains(by)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid breakdown");
        // Current aggregate schema has no demographic columns.
        return List.of();
    }
}

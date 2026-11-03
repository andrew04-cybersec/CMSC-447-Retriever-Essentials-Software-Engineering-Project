# Sprint 2 backend implementation (SCRUM-77/78/79/80, 87/95/96/97, 98/99/100/101)

## Apply the database migration first

From the repository root, after applying this patch:

```powershell
& "C:\Program Files\PostgreSQL\18\bin\psql.exe" -U postgres -d retriever_essentials -f .\db\migrations\005_add_import_rejection.sql
```

The existing schema must also have the `meals_provided` migration (002) applied for the existing Python importer. The HTTP uploader uses the base event columns and does not require `meals_provided` to insert.

## HTTP routes

- `GET /api/summary?from=2025-09-01&to=2025-12-31`: date-filtered totals for service events, students served, items distributed, pounds distributed, and cases opened.
- `GET /api/metrics?from=2025-09-01&to=2025-12-31&department=Retriever%20Care`: department breakdown; `department` is optional.
- `POST /api/upload`: multipart form with field `file`, UTF-8 CSV, maximum 10 MB. Accepts either existing Retriever Essentials/Pantrysoft export columns, Retriever Care export columns, or normalized `event_date,department,service_type,students_served` columns (also accepts `department_code` with `RE`/`CARE`). Responds with `status`, `rows_read`, `rows_imported`, `rows_rejected`, and `errors` (line number and safe reason only).

The uploader rejects ID-like headers and values resembling email, SSN, phone or long numeric identifiers. It checks dates, nonnegative numeric fields, known service categories and departments, and duplicate events. Rejected row values are never stored in the rejection table or returned to the client. `import_rejection` is metadata-only and has no raw row column.

## Local validation

```powershell
cd backend
$env:DB_PASSWORD="<your local password>"
.\mvnw.cmd test
.\mvnw.cmd spring-boot:run
```

In another PowerShell terminal:

```powershell
(Invoke-RestMethod 'http://localhost:8080/api/summary?from=2025-09-01&to=2025-12-31')
Invoke-RestMethod 'http://localhost:8080/api/metrics'
Invoke-RestMethod -Method Post -Uri 'http://localhost:8080/api/upload' -Form @{file=Get-Item '.\data\mock\retriever_care_export.csv'}
python .\scripts\test_import_validation.py
```

**Important:** If your team has not implemented authorization, these routes are not access-controlled. Do not expose them publicly or upload real student data until authentication, authorization, and privacy review are complete. Test using de-identified mock data only.

## Integration caveats

This patch was prepared from the supplied Git archive. The separate `sprint2-data-layer` branch was not included in the archive and could not be inspected. Check for overlapping teammate changes before merging. This environment could compile the standalone Java validation class and run the Python validation tests, but could not run Maven/Spring Boot integration tests against your local PostgreSQL instance. Run the commands above before committing or merging.

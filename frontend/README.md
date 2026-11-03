# Basic Needs Impact Dashboard: frontend

A dependency-free single-page app (plain HTML, CSS and JavaScript). It uses the Tailwind CDN and
Chart.js 4.4.1 from a CDN, so there is no build step.

## Files

| File | Purpose |
|---|---|
| `index.html` | Page layout: sign-in / request-access / invite panes, dashboard tabs, upload and profile dialogs |
| `style.css` | UMBC black, gold (#FDB515) and red (#D31145) theme, plus print styles for the PDF briefing |
| `app.js` | All behaviour: API calls, charts, tables, upload, stories, user management, upload history |

## Features

- KPI tiles and Chart.js charts (trend, service mix, department comparison, breakdowns) with chart/table toggle
- Date range presets, group-by, and department filter
- CSV upload with per-row accept/reject results
- Student stories, audit log, and a print-to-PDF executive briefing
- Role-based screens: Viewer, Contributor, Auditor, Administrator
- Request access with a UMBC email, invitation links, and an administrator Users screen
- Contributor upload history with delete (so bad uploads can be replaced), and "My profile"

## Backend compatibility (please read)

This frontend was built against a Spring Boot + MySQL API that is **not** in this repository. It calls
these endpoints, relative to the same origin:

- Auth and accounts: `/api/auth/login`, `/api/auth/logout`, `/api/auth/request-access`, `/api/auth/invite`,
  `/api/auth/accept-invite`, `/api/me`, `/api/me/password`, `/api/admin/users`, `/api/admin/invites`
- Dashboard data: `/api/departments`, `/api/summary`, `/api/metrics`, `/api/metrics/breakdown`,
  `/api/metrics/table`, `/api/stories`
- Upload: `/api/upload`, `/api/upload/batches`
- Audit: `/api/audit-log`, `/api/audit/export`

The current `backend/` here exposes only `/api/summary`, `/api/metrics`, `/api/events` and `/api/upload`
(no login, different response shapes). Until the backend adds the endpoints above, or this frontend is
adapted to the existing ones, the sign-in screen will not work against it. Aligning the two is the
next step for the team.

## Running it

Serve the folder from the same origin as the API (for example, copy it into Spring Boot's
`src/main/resources/static/`). Opening `index.html` straight from disk will not reach the API.

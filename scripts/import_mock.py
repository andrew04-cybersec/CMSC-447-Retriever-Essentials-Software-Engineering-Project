"""
Load mock department exports into the service_event table.

SCRUM-38. Reads data/mock/*.csv, standardizes onto the schema: db/schema.sql

Rows that cannot be parsed are rejected and written to a log instead of being dropped.
"""
import argparse
import csv
import os
import re
import sys
from datetime import datetime
from pathlib import Path

import psycopg2
from psycopg2.extras import execute_batch
from pii_patterns import scan_header, scan_row

# config

DB = {
    "host": os.getenv("PGHOST", "localhost"),
    "port": os.getenv("PGPORT", "5432"),
    "dbname": os.getenv("PGDATABASE", "retriever_essentials"),
    "user": os.getenv("PGUSER", "postgres"),
    "password": os.getenv("PGPASSWORD", ""),
}

ROOT = Path(__file__).resolve().parent.parent
MOCK_DIR = ROOT / "data" / "mock"
REJECT_LOG = ROOT / "data" / "mock" / "import_rejects.csv"

RE_FILE = MOCK_DIR / "retriever_essentials_pantrysoft_export.csv"
CARE_FILE = MOCK_DIR / "retriever_care_export.csv"

# Normalized cross-department rollup. Keys are lowercased source values.
# Needs stakeholder confirmation.
SERVICE_CATEGORY = {
    "pantry visit": "Food Assistance",
    "food distribution": "Food Assistance",
    "snap screening": "Benefits Screening",
    "case management": "Case Management",
    "emergency aid": "Emergency Assistance",
    "basic needs referral": "Referral",
    "housing support": "Housing Assistance",
}

# Site names that differ between exports of the same physical location.
# Keys are the folded form produced by site_key() below, so punctuation and
# spacing variants do not each need their own entry. Only genuinely different
# wording for the same place belongs here. SCRUM-280.
SITE_ALIASES = {
    # Retriever Essentials locations
    "commons popup": "Commons Pop-Up",
    "the commons popup": "Commons Pop-Up",
    "commons": "Commons Pop-Up",
    "library popup": "Library Pop-Up",
    "the library popup": "Library Pop-Up",
    "albin o kuhn library popup": "Library Pop-Up",
    "retriever essentials pantry": "The Retriever Essentials Pantry",
    "the retriever essentials pantry": "The Retriever Essentials Pantry",
    "re pantry": "The Retriever Essentials Pantry",
    "main pantry": "The Retriever Essentials Pantry",

    # Retriever CARE programs. CARE reports a program name where Essentials
    # reports a physical location, and both land in service_event.site.
    # docs/site-alias-audit.md records why that is flagged rather than fixed.
    "retriever care": "Retriever Care",
    "retriever c a r e": "Retriever Care",
    "care": "Retriever Care",
    "basic needs support": "Basic Needs Support",
    "basic needs": "Basic Needs Support",
    "emergency assistance": "Emergency Assistance",
    "emergency aid program": "Emergency Assistance",
}

# Every value SITE_ALIASES can produce. check_integrity.py imports this so an
# unresolved spelling variant fails the check instead of quietly becoming an
# extra entry in the dashboard site filter.
KNOWN_SITES = set(SITE_ALIASES.values())

DATE_FORMATS = ("%m/%d/%Y", "%Y-%m-%d", "%m-%d-%Y", "%Y/%m/%d")
PII_PATTERNS = {
    "email address": re.compile(r"\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b"),
    "phone number": re.compile(r"\b(?:\+?1[-.\s]?)?\(?\d{3}\)?[-.\s]?\d{3}[-.\s]?\d{4}\b"),
    "SSN": re.compile(r"\b\d{3}-\d{2}-\d{4}\b"),
}


def find_pii(row):
    """Return the type of PII-looking data found in a source row, or None."""
    for value in row.values():
        text = str(value or "")
        for pii_type, pattern in PII_PATTERNS.items():
            if pattern.search(text):
                return pii_type
    return None


# cleaning helpers

def parse_date(raw):
    """Accept either department's date convention. Returns None if unparseable."""
    raw = (raw or "").strip()
    if not raw:
        return None
    for fmt in DATE_FORMATS:
        try:
            return datetime.strptime(raw, fmt).date()
        except ValueError:
            continue
    return None


def parse_number(raw, cast=int):
    """
    Blank means NOT REPORTED, which is NULL - not zero.
    SUM() ignores NULL, so a missing weight will not be read as 'this site distributed zero pounds'.
    """
    raw = (raw or "").strip()
    if raw == "":
        return None
    try:
        return cast(float(raw))
    except ValueError:
        return None


def site_key(raw):
    """
    Fold a site name down to the form SITE_ALIASES is keyed on.

    Lowercases, turns hyphens and periods into spaces and collapses runs of
    whitespace, then rejoins 'pop up' into one token, so 'Commons Pop-Up',
    'commons popup' and 'COMMONS  POP UP' all reduce to 'commons popup' and
    resolve through a single alias entry.
    """
    s = (raw or "").strip().lower()
    for ch in "-._/":
        s = s.replace(ch, " ")
    s = " ".join(s.split())
    return s.replace("pop up", "popup")


def normalize_site(raw):
    """
    Resolve a reported site to its canonical name.

    An unrecognized name is returned as reported rather than dropped, since a
    new pop-up location is a legitimate thing to see in an export. The
    integrity check is what reports it, so a genuinely new site gets added to
    SITE_ALIASES deliberately instead of appearing by accident.
    """
    raw = (raw or "").strip()
    if not raw:
        return None
    return SITE_ALIASES.get(site_key(raw), raw)


def categorize(service_type):
    """Map a department's own wording onto the shared category."""
    return SERVICE_CATEGORY.get((service_type or "").strip().lower())


def title_service(service_type):
    """
    Store a consistently cased version of the department's own term. 'snap screening' and 'SNAP Screening' should not be two different types.
    """
    s = (service_type or "").strip()
    return " ".join(w.upper() if w.upper() == "SNAP" else w.capitalize()
                    for w in s.split())


# extraction

def read_essentials(path):
    """Retriever Essentials / Pantrysoft export."""
    out, rejects = [], []
    with open(path, newline="", encoding="utf-8-sig") as fh:
        reader = csv.DictReader(fh)
        header_findings = scan_header(reader.fieldnames or [])
        if header_findings:
            raise ValueError(f"Sensitive columns in {path.name}; upload rejected")
        for lineno, row in enumerate(reader, start=2):
            findings = scan_row(row)
            pii_type = findings[0][1] if findings else find_pii(row)
            if pii_type:
                rejects.append(
                    (path.name, lineno, f"PII detected: {pii_type}", "[REDACTED]")
                )
                continue
            event_date = parse_date(row.get("Date"))
            raw_service = row.get("Service Type", "")
            category = categorize(raw_service)

            if event_date is None:
                rejects.append((path.name, lineno, "unparseable date", "[REDACTED]"))
                continue
            if category is None:
                rejects.append((path.name, lineno, "unknown service type", "[REDACTED]"))
                continue

            out.append({
                "department_name": "Retriever Essentials",
                "event_date": event_date,
                "site": normalize_site(row.get("Location")),
                "service_type": title_service(raw_service),
                "service_category": category,
                "students_served": parse_number(row.get("Unique Visitors")),
                "items_distributed": parse_number(row.get("Items Distributed")),
                "weight_lbs": parse_number(row.get("Weight (lbs)"), float),
                "meals_provided": parse_number(row.get("Meals Provided")),
                "case_count": None,
                "referral_source": None,
                "source_file": path.name,
            })
    return out, rejects


def read_care(path):
    """Retriever Care intake export."""
    out, rejects = [], []
    with open(path, newline="", encoding="utf-8-sig") as fh:
        reader = csv.DictReader(fh)
        header_findings = scan_header(reader.fieldnames or [])
        if header_findings:
            raise ValueError(f"Sensitive columns in {path.name}; upload rejected")
        for lineno, row in enumerate(reader, start=2):
            findings = scan_row(row)
            pii_type = findings[0][1] if findings else find_pii(row)
            if pii_type:
                rejects.append(
                    (path.name, lineno, f"PII detected: {pii_type}", "[REDACTED]")
                )
                continue
            event_date = parse_date(row.get("date_of_service"))
            raw_service = row.get("case_type", "")
            category = categorize(raw_service)

            if event_date is None:
                rejects.append((path.name, lineno, "unparseable date", "[REDACTED]"))
                continue
            if category is None:
                rejects.append((path.name, lineno, "unknown case type", "[REDACTED]"))
                continue

            referral = (row.get("referral_source") or "").strip() or None

            out.append({
                "department_name": "Retriever Care",
                "event_date": event_date,
                "site": normalize_site(row.get("program")),
                "service_type": title_service(raw_service),
                "service_category": category,
                "students_served": parse_number(row.get("students_served")),
                "items_distributed": None,
                "weight_lbs": None,
                "meals_provided": None,
                "case_count": parse_number(row.get("num_cases")),
                "referral_source": referral,
                "source_file": path.name,
            })
    return out, rejects


# dedupe

def dedupe(rows):
    """
    Two rows are the same event if department (or date, site, service type and every reported count) match.
    """
    seen, kept, dupes = set(), [], []
    for r in rows:
        key = (
            r["department_name"], r["event_date"], r["site"], r["service_type"],
            r["students_served"], r["items_distributed"],
            r["weight_lbs"], r["meals_provided"],
            r["case_count"], r["referral_source"],
        )
        if key in seen:
            dupes.append((r["source_file"], "-", "duplicate row", "[REDACTED]"))
            continue
        seen.add(key)
        kept.append(r)
    return kept, dupes


# load

INSERT = """
INSERT INTO service_event
    (department_id, event_date, site, service_type, service_category,
     students_served, items_distributed, weight_lbs, meals_provided,
     case_count, referral_source, source_file)
VALUES
    ((SELECT id FROM department WHERE name = %(department_name)s),
     %(event_date)s, %(site)s, %(service_type)s,
     %(service_category)s, %(students_served)s, %(items_distributed)s,
     %(weight_lbs)s, %(meals_provided)s,
     %(case_count)s, %(referral_source)s, %(source_file)s)
"""


EXISTING = """
SELECT department_id, event_date, site, service_type,
       students_served, items_distributed, weight_lbs, meals_provided,
       case_count, referral_source
FROM service_event
"""


def row_key(r):
    """
    Identity of one record, matching the key used by dedupe().
    Weight is normalized to float because Postgres returns NUMERIC as Decimal
    and the incoming value is a float, so the two would never compare equal.
    """
    w = r["weight_lbs"]
    return (
        r["department_id"], r["event_date"], r["site"], r["service_type"],
        r["students_served"], r["items_distributed"],
        None if w is None else float(w),
        r["meals_provided"], r["case_count"], r["referral_source"],
    )


def load(rows, truncate=False):
    """
    Returns (inserted, skipped).

    Without --truncate, rows already present in the database are skipped
    rather than inserted again, so re-running the importer on a file that has
    already been loaded is a no-op (SCRUM-88). dedupe() only catches
    duplicates within a single run; this catches them across runs.
    """
    conn = psycopg2.connect(**DB)
    skipped = 0
    try:
        with conn, conn.cursor() as cur:
            cur.execute("""
                INSERT INTO department (name, source_system)
                VALUES
                    ('Retriever Essentials', 'Pantrysoft'),
                    ('Retriever Care', 'Retriever Care')
                ON CONFLICT (name) DO NOTHING
            """)

            if truncate:
                cur.execute("TRUNCATE service_event RESTART IDENTITY")
            else:
                cur.execute(EXISTING)
                stored = {
                    (d, dt, si, st, ss, it,
                     None if w is None else float(w), mp, cc, rs)
                    for d, dt, si, st, ss, it, w, mp, cc, rs in cur.fetchall()
                }
                if stored:
                    cur.execute("SELECT id, name FROM department")
                    department_ids = {name: id for id, name in cur.fetchall()}
                    fresh = [r for r in rows if row_key({**r, "department_id": department_ids[r["department_name"]]}) not in stored]
                    skipped = len(rows) - len(fresh)
                    rows = fresh
            if rows:
                execute_batch(cur, INSERT, rows, page_size=200)
    finally:
        conn.close()
    return len(rows), skipped


def write_rejects(rejects):
    if not rejects:
        return
    with open(REJECT_LOG, "w", newline="", encoding="utf-8") as fh:
        w = csv.writer(fh)
        w.writerow(["source_file", "line", "reason", "row"])
        w.writerows(rejects)



def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true",
                    help="parse and report without touching the database")
    ap.add_argument("--truncate", action="store_true",
                    help="empty service_event before loading")
    args = ap.parse_args()

    for f in (RE_FILE, CARE_FILE):
        if not f.exists():
            sys.exit(f"missing input file: {f}")

    re_rows, re_rejects = read_essentials(RE_FILE)
    care_rows, care_rejects = read_care(CARE_FILE)

    rows, dupes = dedupe(re_rows + care_rows)
    rejects = re_rejects + care_rejects + dupes

    total_read = len(re_rows) + len(care_rows) + len(re_rejects) + len(care_rejects)

    print(f"  read      {total_read} rows")
    print(f"  loading   {len(rows)}")
    print(f"  rejected  {len(rejects)}")
    for r in rejects:
        print(f"      {r[0]} line {r[1]}: {r[2]}")

    write_rejects(rejects)

    if args.dry_run:
        print("\ndry run - database untouched")
        return

    inserted, skipped = load(rows, truncate=args.truncate)
    print(f"\nloaded {inserted} rows into service_event")
    if skipped:
        print(f"skipped {skipped} rows already present in the database")
    if rejects:
        print(f"rejects written to {REJECT_LOG}")


if __name__ == "__main__":
    main()

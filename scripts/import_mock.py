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

def find_csv(*keywords):
    """
    Locate a CSV in data/mock by keyword, tolerating spaces, underscores,
    hyphens and browser-added suffixes in the filename.
    """
    for path in sorted(MOCK_DIR.glob("*.csv")):
        flat = path.stem.lower().replace("_", " ").replace("-", " ")
        if all(k in flat for k in keywords):
            return path
    return None


RE_FILE = find_csv("essentials")
CARE_FILE = find_csv("care")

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
SITE_ALIASES = {
    "commons popup": "Commons Pop-Up",
    "commons pop-up": "Commons Pop-Up",
    "library popup": "Library Pop-Up",
    "library pop-up": "Library Pop-Up",
}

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


def normalize_site(raw):
    raw = (raw or "").strip()
    if not raw:
        return None
    return SITE_ALIASES.get(raw.lower(), raw)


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
        for lineno, row in enumerate(csv.DictReader(fh), start=2):
            pii_type = find_pii(row)
            if pii_type:
                rejects.append(
                    (path.name, lineno, f"PII detected: {pii_type}", "[REDACTED]")
                )
                continue
            event_date = parse_date(row.get("Date"))
            raw_service = row.get("Service Type", "")
            category = categorize(raw_service)

            if event_date is None:
                rejects.append((path.name, lineno, "unparseable date", str(row)))
                continue
            if category is None:
                rejects.append((path.name, lineno, "unknown service type", str(row)))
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
                "case_count": None,
                "referral_source": None,
                "source_file": path.name,
            })
    return out, rejects


def read_care(path):
    """Retriever Care intake export."""
    out, rejects = [], []
    with open(path, newline="", encoding="utf-8-sig") as fh:
        for lineno, row in enumerate(csv.DictReader(fh), start=2):
            pii_type = find_pii(row)
            if pii_type:
                rejects.append(
                    (path.name, lineno, f"PII detected: {pii_type}", "[REDACTED]")
                )
                continue
            event_date = parse_date(row.get("date_of_service"))
            raw_service = row.get("case_type", "")
            category = categorize(raw_service)

            if event_date is None:
                rejects.append((path.name, lineno, "unparseable date", str(row)))
                continue
            if category is None:
                rejects.append((path.name, lineno, "unknown case type", str(row)))
                continue

            referral = (row.get("referral_source") or "").strip() or None

            out.append({
                "department_name": "Retriever Care",
                "event_date": event_date,
                "site": (row.get("program") or "").strip() or None,
                "service_type": title_service(raw_service),
                "service_category": category,
                "students_served": parse_number(row.get("students_served")),
                "items_distributed": None,
                "weight_lbs": None,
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
            r["weight_lbs"], r["case_count"], r["referral_source"],
        )
        if key in seen:
            dupes.append((r["source_file"], "-", "duplicate row", str(key)))
            continue
        seen.add(key)
        kept.append(r)
    return kept, dupes


# load

INSERT = """
INSERT INTO service_event
    (department_id, event_date, site, service_type, service_category,
     students_served, items_distributed, weight_lbs,
     case_count, referral_source, source_file)
VALUES
    ((SELECT id FROM department WHERE name = %(department_name)s),
     %(event_date)s, %(site)s, %(service_type)s,
     %(service_category)s, %(students_served)s, %(items_distributed)s,
     %(weight_lbs)s, %(case_count)s, %(referral_source)s, %(source_file)s)
"""


def load(rows, truncate=False):
    conn = psycopg2.connect(**DB)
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

            execute_batch(cur, INSERT, rows, page_size=200)
    finally:
        conn.close()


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

    if RE_FILE is None or CARE_FILE is None:
        found = "\n      ".join(p.name for p in sorted(MOCK_DIR.glob("*.csv"))) or "(none)"
        sys.exit(
            f"could not find both source CSVs in {MOCK_DIR}\n"
            f"  looking for one filename containing 'essentials' and one containing 'care'\n"
            f"  found: {found}"
        )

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

    load(rows, truncate=args.truncate)
    print(f"\nloaded {len(rows)} rows into service_event")
    if rejects:
        print(f"rejects written to {REJECT_LOG}")


if __name__ == "__main__":
    main()

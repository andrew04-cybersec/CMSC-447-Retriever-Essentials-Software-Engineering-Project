"""
Data integrity checks for the loaded database.

SCRUM-90. Verifies the contents of service_event rather than trusting that the
import did what it reported. Sprint 3 changes the schema for access control,
and this is what catches a change that silently alters the figures the
dashboard reports.

Errors fail the run and exit non-zero. Warnings are reported and do not fail,
because a suspicious value is not the same as an invalid one: the 9999 pound
weight in the mock data is almost certainly a typo but it is not a violation,
and rejecting it would mean discarding real-looking data on a guess.

Usage:
    python scripts/check_integrity.py
    python scripts/check_integrity.py --seed-bad   (proves the checks bite)
"""

import argparse
import os
import sys
from pathlib import Path

import psycopg2

sys.path.insert(0, str(Path(__file__).resolve().parent))
from pii_patterns import flag_value, flag_column  # noqa: E402

DB = {
    "host": os.getenv("PGHOST", "localhost"),
    "port": os.getenv("PGPORT", "5432"),
    "dbname": os.getenv("PGDATABASE", "retriever_essentials"),
    "user": os.getenv("PGUSER", "postgres"),
    "password": os.getenv("PGPASSWORD", ""),
}

KNOWN_CATEGORIES = {
    "Food Assistance", "Benefits Screening", "Case Management",
    "Emergency Assistance", "Referral", "Housing Assistance",
}

EXPECTED_MIN_DATE = "2025-08-01"
EXPECTED_MAX_DATE = "2027-12-31"

errors = []
warnings = []
passed = []


def check(name, ok, detail="", warn=False):
    if ok:
        passed.append(name)
    elif warn:
        warnings.append((name, detail))
    else:
        errors.append((name, detail))


# ---------------------------------------------------------------------------

def run_checks(cur):

    # -- population ---------------------------------------------------------
    cur.execute("SELECT COUNT(*) FROM service_event")
    total = cur.fetchone()[0]
    check("table is populated", total > 0, "service_event is empty")
    print(f"  service_event rows: {total}")

    cur.execute("SELECT COUNT(*) FROM department")
    depts = cur.fetchone()[0]
    check("departments present", depts >= 2, f"only {depts} department rows")

    # -- required fields ----------------------------------------------------
    cur.execute("""
        SELECT COUNT(*) FROM service_event
        WHERE department_id IS NULL OR event_date IS NULL
           OR service_type IS NULL OR service_category IS NULL
    """)
    n = cur.fetchone()[0]
    check("no nulls in required columns", n == 0,
          f"{n} rows missing a required field")

    # -- referential integrity ---------------------------------------------
    cur.execute("""
        SELECT COUNT(*) FROM service_event e
        LEFT JOIN department d ON d.id = e.department_id
        WHERE d.id IS NULL
    """)
    n = cur.fetchone()[0]
    check("every record resolves to a department", n == 0,
          f"{n} rows reference a missing department")

    # -- non-negative measures ---------------------------------------------
    cur.execute("""
        SELECT COUNT(*) FROM service_event
        WHERE students_served   < 0 OR items_distributed < 0
           OR weight_lbs        < 0 OR case_count        < 0
           OR meals_provided    < 0
    """)
    n = cur.fetchone()[0]
    check("no negative measures", n == 0, f"{n} rows carry a negative measure")

    # -- provenance ---------------------------------------------------------
    cur.execute("SELECT COUNT(*) FROM service_event WHERE source_file IS NULL")
    n = cur.fetchone()[0]
    check("every record is attributable to a source file", n == 0,
          f"{n} rows have no source_file (BR-11)")

    # -- category vocabulary ------------------------------------------------
    cur.execute("SELECT DISTINCT service_category FROM service_event")
    found = {r[0] for r in cur.fetchall()}
    unknown = found - KNOWN_CATEGORIES
    check("service categories are from the known set", not unknown,
          f"unmapped categories: {sorted(unknown)}")

    # -- date coverage ------------------------------------------------------
    cur.execute("SELECT MIN(event_date), MAX(event_date) FROM service_event")
    lo, hi = cur.fetchone()
    check("date coverage is within the expected window",
          lo is not None and str(lo) >= EXPECTED_MIN_DATE and str(hi) <= EXPECTED_MAX_DATE,
          f"coverage {lo} to {hi} falls outside {EXPECTED_MIN_DATE}..{EXPECTED_MAX_DATE}")
    print(f"  date coverage: {lo} to {hi}")

    # -- department-specific measures stay department-specific --------------
    cur.execute("""
        SELECT COUNT(*) FROM service_event e
        JOIN department d ON d.id = e.department_id
        WHERE d.name = 'Retriever Care'
          AND (e.weight_lbs IS NOT NULL
            OR e.items_distributed IS NOT NULL
            OR e.meals_provided IS NOT NULL)
    """)
    n = cur.fetchone()[0]
    check("no Essentials-only measures on CARE rows", n == 0,
          f"{n} CARE rows carry a measure CARE does not report")

    cur.execute("""
        SELECT COUNT(*) FROM service_event e
        JOIN department d ON d.id = e.department_id
        WHERE d.name = 'Retriever Essentials' AND e.case_count IS NOT NULL
    """)
    n = cur.fetchone()[0]
    check("no CARE-only measures on Essentials rows", n == 0,
          f"{n} Essentials rows carry a case count")

    cur.execute("""
        SELECT COUNT(*) FROM service_event
        WHERE meals_provided IS NOT NULL AND service_type <> 'Food Distribution'
    """)
    n = cur.fetchone()[0]
    check("meals are reported on food distribution rows only", n == 0,
          f"{n} rows report meals outside food distribution")

    # -- aggregates reconcile ----------------------------------------------
    cur.execute("SELECT COALESCE(SUM(students_served),0) FROM service_event")
    overall = cur.fetchone()[0]
    cur.execute("""
        SELECT COALESCE(SUM(s),0) FROM (
            SELECT SUM(students_served) AS s
            FROM service_event GROUP BY department_id
        ) t
    """)
    by_dept = cur.fetchone()[0]
    check("per-department totals sum to the overall total", overall == by_dept,
          f"overall {overall} vs department sum {by_dept}")

    cur.execute("""
        SELECT COALESCE(SUM(s),0) FROM (
            SELECT SUM(students_served) AS s
            FROM service_event GROUP BY service_category
        ) t
    """)
    by_cat = cur.fetchone()[0]
    check("per-category totals sum to the overall total", overall == by_cat,
          f"overall {overall} vs category sum {by_cat}")

    # -- stored values carry no PII ----------------------------------------
    cur.execute("""
        SELECT column_name FROM information_schema.columns
        WHERE table_name = 'service_event'
    """)
    cols = [r[0] for r in cur.fetchall()]
    bad_cols = [c for c in cols if flag_column(c)]
    check("no column name resembles PII", not bad_cols,
          f"columns flagged: {bad_cols}")

    cur.execute("""
        SELECT site, service_type, service_category, referral_source, source_file
        FROM service_event
    """)
    pii_hits = 0
    for row in cur.fetchall():
        for col, val in zip(
            ("site", "service_type", "service_category",
             "referral_source", "source_file"), row
        ):
            if flag_value(col, val):
                pii_hits += 1
    check("no stored text value matches a PII pattern", pii_hits == 0,
          f"{pii_hits} stored values matched a PII pattern (NFR-PR-1)")

    # -- warnings, not failures --------------------------------------------
    cur.execute("""
        WITH stats AS (
            SELECT PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY weight_lbs) AS p95
            FROM service_event WHERE weight_lbs IS NOT NULL
        )
        SELECT COUNT(*) FROM service_event, stats
        WHERE weight_lbs > stats.p95 * 5
    """)
    n = cur.fetchone()[0]
    check("no extreme weight outliers", n == 0,
          f"{n} rows exceed five times the 95th percentile weight, "
          f"flagged for sponsor confirmation (OI-8)", warn=True)

    cur.execute("SELECT COUNT(*) FROM service_event WHERE case_count = 0")
    n = cur.fetchone()[0]
    check("no zero-activity records", n == 0,
          f"{n} rows report zero cases, meaning unconfirmed (OI-7)", warn=True)

    cur.execute("""
        SELECT COUNT(*) FROM service_event
        WHERE students_served IS NULL
    """)
    n = cur.fetchone()[0]
    check("students served reported on every row", n == 0,
          f"{n} rows did not report students served", warn=True)


def seed_bad_record(cur):
    """Insert a deliberately invalid record so the checks can be seen to fail."""
    cur.execute("""
        INSERT INTO service_event
            (department_id, event_date, site, service_type, service_category,
             students_served, meals_provided, source_file)
        VALUES
            (2, DATE '2026-09-15', 'test@example.com', 'Pantry Visit',
             'Nonexistent Category', 5, 40, NULL)
    """)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--seed-bad", action="store_true",
                    help="insert an invalid record first, to prove the checks fail")
    args = ap.parse_args()

    conn = psycopg2.connect(**DB)
    try:
        with conn, conn.cursor() as cur:
            if args.seed_bad:
                seed_bad_record(cur)
                print("  seeded one deliberately invalid record\n")
            run_checks(cur)
            if args.seed_bad:
                cur.execute("""
                    DELETE FROM service_event
                    WHERE service_category = 'Nonexistent Category'
                """)
                print("\n  seeded record removed")
    finally:
        conn.close()

    print()
    print(f"  passed    {len(passed)}")
    print(f"  warnings  {len(warnings)}")
    print(f"  errors    {len(errors)}")

    for name, detail in warnings:
        print(f"\n  WARNING  {name}\n           {detail}")
    for name, detail in errors:
        print(f"\n  ERROR    {name}\n           {detail}")

    if errors:
        print("\nintegrity check FAILED")
        sys.exit(1)
    print("\nintegrity check passed")


if __name__ == "__main__":
    main()

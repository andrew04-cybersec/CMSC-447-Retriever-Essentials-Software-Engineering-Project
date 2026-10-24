"""
Generate the Sprint 2 mock dataset for the Basic Needs Impact Dashboard.

SCRUM-82. Produces two source exports at production-realistic volume, sized
against the roughly 18,000 transactions per academic year the sponsor
described. Because records are stored as daily aggregates per department per
site per service type, that volume lands at roughly 850 rows rather than
18,000.

Coverage runs Aug 2025 through Dec 2026 so the dashboard can compare Fall
2025, Spring 2026, Summer 2026 and the current Fall 2026 term.

The deliberate data defects from the Sprint 1 set are preserved. They are the
only thing that proves the import pipeline rejects and normalizes anything,
and removing them would make the cleaning logic unverifiable.

Usage:
    python3 generate_mock_data.py [output_dir]
"""

import csv
import random
import sys
from datetime import date, timedelta
from pathlib import Path

SEED = 447
random.seed(SEED)

START = date(2025, 8, 18)
END = date(2026, 12, 18)

# ---------------------------------------------------------------------------
# academic calendar, used for both seasonality and the semester reference table
# ---------------------------------------------------------------------------

TERMS = [
    ("Fall 2025",   "Fall",   date(2025, 8, 27), date(2025, 12, 19), "2025-2026"),
    ("Winter 2026", "Winter", date(2026, 1, 2),  date(2026, 1, 23),  "2025-2026"),
    ("Spring 2026", "Spring", date(2026, 1, 26), date(2026, 5, 21),  "2025-2026"),
    ("Summer 2026", "Summer", date(2026, 6, 1),  date(2026, 8, 7),   "2025-2026"),
    ("Fall 2026",   "Fall",   date(2026, 8, 26), date(2026, 12, 18), "2026-2027"),
]

BREAKS = [
    (date(2025, 11, 26), date(2025, 11, 30)),   # Thanksgiving
    (date(2025, 12, 20), date(2026, 1, 1)),     # winter break
    (date(2026, 3, 15),  date(2026, 3, 22)),    # spring break
    (date(2026, 5, 22),  date(2026, 5, 31)),    # post-spring gap
    (date(2026, 8, 8),   date(2026, 8, 25)),    # pre-fall gap
    (date(2026, 11, 25), date(2026, 11, 29)),   # Thanksgiving
]


def term_for(d):
    for name, ttype, s, e, yr in TERMS:
        if s <= d <= e:
            return name, ttype
    return None, None


def on_break(d):
    return any(s <= d <= e for s, e in BREAKS)


def demand_factor(d):
    """
    Relative demand for a given day. Peaks at the start of a term and again
    before finals, drops over breaks and through the summer.
    """
    name, ttype = term_for(d)
    if name is None or on_break(d):
        return 0.0
    if ttype == "Summer":
        return 0.35
    if ttype == "Winter":
        return 0.30

    _, _, s, e, _ = next(t for t in TERMS if t[0] == name)
    span = (e - s).days or 1
    pos = (d - s).days / span

    if pos < 0.12:          # first two weeks, highest need
        return 1.35
    if pos > 0.85:          # finals run-up
        return 1.20
    if 0.45 < pos < 0.55:   # midterms bump
        return 1.10
    return 1.0


def operating_days():
    d = START
    while d <= END:
        if d.weekday() < 5 and demand_factor(d) > 0:
            yield d
        d += timedelta(days=1)


# ---------------------------------------------------------------------------
# Retriever Essentials (PantrySoft export)
# ---------------------------------------------------------------------------

RE_SITES = [
    ("The Retriever Essentials Pantry", 1.00),
    ("Commons Pop-Up", 0.65),
    ("Library Pop-Up", 0.45),
]

RE_SERVICES = [
    ("Pantry Visit", 0.50),
    ("Food Distribution", 0.32),
    ("SNAP Screening", 0.18),
]


def build_essentials():
    rows = []
    for d in operating_days():
        f = demand_factor(d)
        # one to three site/service combinations per operating day
        n = random.choices([1, 2, 3], weights=[0.30, 0.45, 0.25])[0]
        combos = random.sample(
            [(s, sv) for s, _ in RE_SITES for sv, _ in RE_SERVICES], n
        )
        for site, service in combos:
            site_w = dict(RE_SITES)[site]
            svc_w = dict(RE_SERVICES)[service]
            # calibrated so a full academic year of rows sums to roughly the
            # 18,000 visits the sponsor described
            base = 128 * f * site_w * svc_w

            if service == "SNAP Screening":
                visitors = max(1, int(random.gauss(base * 0.55, base * 0.25)))
                items = ""
                weight = ""
                meals = ""
            elif service == "Food Distribution":
                visitors = max(5, int(random.gauss(base * 2.4, base * 0.5)))
                items = visitors * random.randint(4, 9)
                weight = round(items * random.uniform(0.8, 1.5), 1)
                # packaged meal kits: a separate program, not derived from items
                meals = (int(random.gauss(visitors * 1.8, visitors * 0.4))
                         if random.random() < 0.75 else "")
                if meals != "" and meals < 0:
                    meals = ""
            else:  # Pantry Visit
                visitors = max(3, int(random.gauss(base * 1.6, base * 0.4)))
                items = visitors * random.randint(2, 6)
                weight = round(items * random.uniform(0.6, 1.3), 1)
                meals = ""

            rows.append({
                "Date": d.strftime("%m/%d/%Y"),
                "Location": site,
                "Service Type": service,
                "Unique Visitors": visitors,
                "Items Distributed": items,
                "Weight (lbs)": weight,
                "Meals Provided": meals,
            })
    return rows


# ---------------------------------------------------------------------------
# Retriever CARE (intake system export)
# ---------------------------------------------------------------------------

CARE_PROGRAMS = ["Retriever Care", "Basic Needs Support", "Emergency Assistance"]
CARE_CASE_TYPES = [
    ("Case Management", 0.34),
    ("Emergency Aid", 0.26),
    ("Basic Needs Referral", 0.22),
    ("Housing Support", 0.18),
]
REFERRAL_SOURCES = ["Self", "Faculty", "Dean of Students", "Retriever Essentials", ""]


def build_care():
    rows = []
    for d in operating_days():
        f = demand_factor(d)
        if random.random() > min(0.85, 0.45 + f * 0.3):
            continue
        n = random.choices([1, 2], weights=[0.70, 0.30])[0]
        for _ in range(n):
            ctype = random.choices(
                [c for c, _ in CARE_CASE_TYPES],
                weights=[w for _, w in CARE_CASE_TYPES],
            )[0]
            cases = max(1, int(random.gauss(7 * f, 3)))
            students = cases if random.random() < 0.78 else cases + random.randint(1, 4)
            rows.append({
                "date_of_service": d.strftime("%Y-%m-%d"),
                "program": random.choice(CARE_PROGRAMS),
                "case_type": ctype,
                "num_cases": cases,
                "students_served": students,
                "referral_source": random.choice(REFERRAL_SOURCES),
            })
    return rows


# ---------------------------------------------------------------------------
# deliberate defects, carried forward from the Sprint 1 dataset
# ---------------------------------------------------------------------------

def inject_defects(re_rows, care_rows):
    """
    Each of these mirrors a condition observed in real departmental exports and
    documented in docs/data-inconsistencies.md. They exist so the import
    pipeline can be shown to handle them, and must survive dataset regeneration.
    """
    notes = []

    def at(rows, frac):
        return int(len(rows) * frac)

    # 1. casing variants that would split one category into two chart series
    i = at(re_rows, 0.07); re_rows[i]["Service Type"] = "snap screening"
    notes.append(f"RE row {i}: service type lowercased")
    i = at(re_rows, 0.23); re_rows[i]["Service Type"] = "Pantry visit"
    notes.append(f"RE row {i}: service type mixed case")
    i = at(care_rows, 0.11); care_rows[i]["case_type"] = "emergency aid"
    notes.append(f"CARE row {i}: case type lowercased")

    # 2. site name variant for one physical location
    i = at(re_rows, 0.31); re_rows[i]["Location"] = "Commons Popup"
    notes.append(f"RE row {i}: site name variant")

    # 3. rows breaking their own file's date convention
    i = at(re_rows, 0.44)
    mm, dd, yyyy = re_rows[i]["Date"].split("/")
    re_rows[i]["Date"] = f"{yyyy}-{mm}-{dd}"
    notes.append(f"RE row {i}: ISO date in a US-format file")
    i = at(care_rows, 0.52)
    yyyy, mm, dd = care_rows[i]["date_of_service"].split("-")
    care_rows[i]["date_of_service"] = f"{mm}/{dd}/{yyyy}"
    notes.append(f"CARE row {i}: US date in an ISO-format file")

    # 4. missing values in reported counts
    i = at(re_rows, 0.58); re_rows[i]["Unique Visitors"] = ""
    notes.append(f"RE row {i}: visitors not reported")
    i = at(re_rows, 0.66); re_rows[i]["Weight (lbs)"] = ""
    notes.append(f"RE row {i}: weight not reported")
    i = at(care_rows, 0.29); care_rows[i]["students_served"] = ""
    notes.append(f"CARE row {i}: students served not reported")

    # 5. implausible outlier, loaded rather than rejected, flagged for sponsor
    i = at(re_rows, 0.77); re_rows[i]["Weight (lbs)"] = 9999.0
    notes.append(f"RE row {i}: weight outlier 9999")

    # 6. zero-activity record of unclear meaning
    i = at(care_rows, 0.63); care_rows[i]["num_cases"] = 0
    notes.append(f"CARE row {i}: zero cases reported")

    # 7. exact duplicate rows
    i = at(re_rows, 0.85); re_rows.insert(i + 1, dict(re_rows[i]))
    notes.append(f"RE row {i}: exact duplicate inserted")
    i = at(care_rows, 0.71); care_rows.insert(i + 1, dict(care_rows[i]))
    notes.append(f"CARE row {i}: exact duplicate inserted")

    return notes


# ---------------------------------------------------------------------------

def main():
    out = Path(sys.argv[1] if len(sys.argv) > 1 else ".")
    out.mkdir(parents=True, exist_ok=True)

    re_rows = build_essentials()
    care_rows = build_care()
    notes = inject_defects(re_rows, care_rows)

    re_path = out / "retriever_essentials_pantrysoft_export.csv"
    with open(re_path, "w", newline="", encoding="utf-8") as fh:
        w = csv.DictWriter(fh, fieldnames=[
            "Date", "Location", "Service Type", "Unique Visitors",
            "Items Distributed", "Weight (lbs)", "Meals Provided",
        ])
        w.writeheader()
        w.writerows(re_rows)

    care_path = out / "retriever_care_export.csv"
    with open(care_path, "w", newline="", encoding="utf-8") as fh:
        w = csv.DictWriter(fh, fieldnames=[
            "date_of_service", "program", "case_type",
            "num_cases", "students_served", "referral_source",
        ])
        w.writeheader()
        w.writerows(care_rows)

    visits = sum(int(r["Unique Visitors"]) for r in re_rows
                 if str(r["Unique Visitors"]).strip())
    students = sum(int(r["students_served"]) for r in care_rows
                   if str(r["students_served"]).strip())

    print(f"  retriever essentials  {len(re_rows)} rows -> {re_path.name}")
    print(f"  retriever care        {len(care_rows)} rows -> {care_path.name}")
    print(f"  total                 {len(re_rows) + len(care_rows)} rows")
    print(f"  coverage              {START} to {END}")
    print(f"  RE visits recorded    {visits}")
    print(f"  CARE students served  {students}")
    print(f"  deliberate defects    {len(notes)}")
    for n in notes:
        print(f"      {n}")


if __name__ == "__main__":
    main()

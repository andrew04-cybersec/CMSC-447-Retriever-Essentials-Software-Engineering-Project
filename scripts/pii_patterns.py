"""
PII detection patterns for import validation.

SCRUM-84. Shared by the import pipeline, the data integrity checks, and the
backend validation work in SCRUM-87/95.

Two layers, because they catch different mistakes:

  COLUMN layer  - a source export arrives with a column that should never
                  have been sent at all, such as student_name or campus_id.
                  Caught by name before any value is read.

  VALUE  layer  - a column that is supposed to hold a count or a category
                  turns out to contain an identifier, usually because someone
                  pasted the wrong export. Caught by matching the value.

The value patterns are deliberately narrow. A loose pattern that also matches
legitimate data is worse than no pattern, because every false positive rejects
a real record and the team learns to ignore the log. Personal names are
therefore NOT matched by value: "Retriever Essentials" and "Dean of Students"
both look exactly like a first and last name, so name detection happens at the
column layer only.

A rejection recorded by these rules must never reproduce the offending value
in a log file. The log would then become the record the rejection existed to
prevent. See NFR-PR-5.
"""

import datetime as _dt
import re

# ---------------------------------------------------------------------------
# column layer
# ---------------------------------------------------------------------------

# Substrings that should never appear in a column name on an export sent to
# this system. Matched case-insensitively against the normalized column name.
PII_COLUMN_TOKENS = (
    "ssn", "social_security",
    "student_id", "studentid", "campus_id", "campusid",
    "id_number", "idnumber", "student_number", "studentnumber",
    "first_name", "firstname", "last_name", "lastname",
    "full_name", "fullname", "student_name", "studentname",
    "surname", "given_name", "middle_name",
    "email", "e_mail", "phone", "mobile", "telephone",
    "address", "street", "zip", "postal",
    "dob", "date_of_birth", "dateofbirth", "birth_date", "birthdate",
    "gender", "ethnicity", "race",
    "username", "netid", "net_id", "login",
)

# Column names that contain a token above but are legitimate in this system.
# Checked before the token match so they are not rejected.
COLUMN_ALLOWLIST = (
    "department_name",
    "program_name",
    "semester_name",
    "category_name",
    "type_name",
    "location_name",
    "system_name",
    "vendor_name",
    "tier_name",
    "source_filename",
    "site",
)


def normalize_column(name):
    return re.sub(r"[^a-z0-9]+", "_", (name or "").strip().lower()).strip("_")


def flag_column(name):
    """
    Returns the offending token if the column name should not be present,
    otherwise None.
    """
    n = normalize_column(name)
    if n in COLUMN_ALLOWLIST:
        return None
    for token in PII_COLUMN_TOKENS:
        if token in n:
            return token
    return None


# ---------------------------------------------------------------------------
# value layer
# ---------------------------------------------------------------------------

VALUE_PATTERNS = {
    "email address":
        re.compile(r"^[^@\s]+@[^@\s]+\.[A-Za-z]{2,}$"),

    "US social security number":
        re.compile(r"^\d{3}-\d{2}-\d{4}$"),

    "long digit run resembling an identifier":
        # 7 to 12 digits with no separators. Real counts in this system are
        # at most four digits, so anything this long is not a measure.
        re.compile(r"^\d{7,12}$"),

    "phone number":
        re.compile(r"^(\+?1[\s.-]?)?\(?\d{3}\)?[\s.-]\d{3}[\s.-]\d{4}$"),

    "date of birth style value":
        # A date in a field that should not contain one. Only applied to
        # columns that are not themselves date columns.
        re.compile(r"^(19|20)\d{2}[-/]\d{1,2}[-/]\d{1,2}$|^\d{1,2}[-/]\d{1,2}[-/](19|20)\d{2}$"),
}

# Columns where a date is the expected content, so the date pattern is skipped.
# Includes the grouping labels returned by the aggregate queries, since
# DATE_TRUNC output is a date by design and is not a date of birth.
DATE_COLUMNS = (
    "date", "date_of_service", "event_date", "start_date", "end_date",
    "month", "week", "day", "period", "term", "loaded_at", "log_timestamp",
)


def flag_value(column, value):
    """
    Returns a description of the matched pattern if a value looks like PII,
    otherwise None. The value itself is never returned.

    A value that is already a date or datetime object is a typed date column,
    not a text field that happens to contain a date, so the date-of-birth
    pattern does not apply to it. Without this, every DATE_TRUNC grouping in
    the monthly query reads as a false positive.
    """
    if isinstance(value, (_dt.date, _dt.datetime)):
        return None
    v = str(value or "").strip()
    if not v:
        return None
    n = normalize_column(column)
    for label, pattern in VALUE_PATTERNS.items():
        if label == "date of birth style value" and n in DATE_COLUMNS:
            continue
        if pattern.match(v):
            return label
    return None


def scan_row(row):
    """
    Checks one row as a dict of column to value. Returns a list of
    (column, reason) for anything flagged. Empty list means clean.

    Reasons name the pattern, never the value.
    """
    findings = []
    for col, val in row.items():
        token = flag_column(col)
        if token:
            findings.append((col, f"column name contains '{token}'"))
            continue
        label = flag_value(col, val)
        if label:
            findings.append((col, f"value matches {label}"))
    return findings


def scan_header(columns):
    """Checks column names only, before any row is read."""
    return [(c, f"column name contains '{t}'")
            for c in columns if (t := flag_column(c))]

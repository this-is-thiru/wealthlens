"""W-608: builds backend/src/main/resources/data/portfolio/nav-2018-01-31.json from AMFI's NAV history for 31-Jan-2018 (D-1518).

Usage from the repo root:
    python3 -I docs/taxplanning-build/tools/w608_nav_2018.py <repo> <file>

where <file> is the download of
    https://portal.amfiindia.com/DownloadNAVHistoryReport_Po.aspx?frmdt=31-Jan-2018

Each ISIN of a scheme row gets the row's NAV as written. An ISIN with a quote in W-590's valuations-2018-01-31.json was
listed, so its exchange high governs: it is left out and printed. A cell not of an ISIN's shape is printed and skipped.
An ISIN given two different NAVs stops the run, but for CONFLICTING_ISINS, which the owner chose to leave out (2026-12-22).
"""

import decimal
import hashlib
import json
import os
import re
import sys

VALUED_ON = "2018-01-31"
NAV_DATE = "31-Jan-2018"
FIELD_COUNT = 8
ISIN_SHAPE = re.compile(r"[A-Z]{2}[A-Z0-9]{9}[0-9]")
# AMFI gives INF204KB1304 to schemes 139251 (12.1653) and 139252 (11.9363); the file does not say which is right.
CONFLICTING_ISINS = {"INF204KB1304"}
SOURCE_URL = "https://portal.amfiindia.com/DownloadNAVHistoryReport_Po.aspx?frmdt=31-Jan-2018"
DATA_DIR = "backend/src/main/resources/data/portfolio"


def positive_nav(text):
    try:
        nav = decimal.Decimal(text)
    except decimal.InvalidOperation:
        return False
    return nav.is_finite() and nav > 0


def read_navs(text):
    navs = {}
    rows = 0
    without_nav = []
    skipped = []
    for line in text.splitlines():
        fields = [field.strip() for field in line.split(";")]
        if len(fields) != FIELD_COUNT or fields[7] != NAV_DATE:
            continue
        scheme_code, scheme_name, isins, nav = fields[0], fields[1], fields[4:6], fields[6]
        if not positive_nav(nav):
            without_nav.append(f"{scheme_code} {scheme_name}: {nav!r}")
            continue
        rows += 1
        for isin in filter(None, isins):
            if not ISIN_SHAPE.fullmatch(isin) or isin in CONFLICTING_ISINS:
                skipped.append(f"{isin} {scheme_code} {scheme_name} {nav}")
                continue
            existing = navs.get(isin)
            if existing is None:
                navs[isin] = {"isin": isin, "schemeCode": scheme_code, "schemeName": scheme_name, "nav": nav}
            elif decimal.Decimal(existing["nav"]) != decimal.Decimal(nav):
                sys.exit(f"{isin} has two NAVs: {existing['nav']} ({existing['schemeCode']}) and {nav} ({scheme_code})")
    return navs, rows, without_nav, skipped


def main():
    if len(sys.argv) != 3:
        sys.exit("Usage: python3 -I docs/taxplanning-build/tools/w608_nav_2018.py <repo> <file>")
    repo, source_path = sys.argv[1], sys.argv[2]

    with open(source_path, "rb") as f:
        raw = f.read()
    navs, rows, without_nav, skipped = read_navs(raw.decode("utf-8-sig"))

    with open(os.path.join(repo, DATA_DIR, "valuations-2018-01-31.json"), encoding="utf-8") as f:
        quoted = {quote["isin"] for quote in json.load(f)["quotes"]}
    listed = [navs[isin] for isin in sorted(navs) if isin in quoted]
    unlisted = [navs[isin] for isin in sorted(navs) if isin not in quoted]

    payload = {
        "valuedOn": VALUED_ON,
        "source": {"url": SOURCE_URL, "sha256": hashlib.sha256(raw).hexdigest()},
        "navs": [{key: row[key] for key in ("isin", "schemeCode", "nav")} for row in unlisted],
    }
    with open(os.path.join(repo, DATA_DIR, "nav-2018-01-31.json"), "w", encoding="utf-8") as f:
        json.dump(payload, f, indent=2, ensure_ascii=False)
        f.write("\n")

    print(f"rows with a NAV: {rows}")
    print(f"rows without a positive NAV: {len(without_nav)}")
    for row in without_nav:
        print(f"  {row}")
    print(f"cells skipped (not an ISIN, or two NAVs): {len(skipped)}")
    for row in skipped:
        print(f"  {row}")
    print(f"ISINs: {len(navs)}")
    print(f"left out as listed: {len(listed)}")
    for row in listed:
        print(f"  {row['isin']} {row['schemeCode']} {row['schemeName']} {row['nav']}")
    print(f"written: {len(unlisted)}")


if __name__ == "__main__":
    main()

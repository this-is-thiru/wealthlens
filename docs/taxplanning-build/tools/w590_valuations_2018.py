"""W-590: builds backend/src/main/resources/data/portfolio/valuations-2018-01-31.json from January 2018 NSE and BSE bhavcopies (D-1513).

Usage from the repo root:
    python3 -I docs/taxplanning-build/tools/w590_valuations_2018.py <repo> <dir>

where <dir> holds the downloaded January 2018 weekday bhavcopy zips:
  - NSE: cmDDJAN2018bhav.csv.zip (from https://archives.nseindia.com/content/historical/EQUITIES/2018/JAN/)
  - BSE: EQ_ISINCODE_DD0118.zip  (from https://www.bseindia.com/download/BhavCopy/Equity/)

Per (ISIN, exchange), takes the HIGH on 2018-01-31, or else the HIGH on the latest earlier January 2018 trading day
recorded with that quotedOn date. Filters NSE to series EQ, BE, BZ, SM, ST, MF, IV, IT and BSE to SC_TYPE Q.
Run whenever the source bhavcopies change; the generated JSON is committed to the repository.
"""
import csv
import datetime
import decimal
import hashlib
import io
import json
import os
import sys
import zipfile

VALUED_ON = "2018-01-31"
NSE_SERIES = {"EQ", "BE", "BZ", "SM", "ST", "MF", "IV", "IT"}
BSE_SC_TYPES = {"Q"}
NSE_BASE_URL = "https://archives.nseindia.com/content/historical/EQUITIES/2018/JAN/"
BSE_BASE_URL = "https://www.bseindia.com/download/BhavCopy/Equity/"


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def read_zip_rows(path):
    with zipfile.ZipFile(path) as zf:
        names = [n for n in zf.namelist() if n.lower().endswith(".csv")]
        if len(names) != 1:
            raise ValueError(f"Expected 1 CSV in {path}, found {names}")
        with zf.open(names[0]) as raw:
            text = io.TextIOWrapper(raw, encoding="utf-8-sig", newline="")
            reader = csv.DictReader(text)
            for row in reader:
                yield {k.strip(): (v.strip() if v is not None else "") for k, v in row.items() if k is not None}


def update_day(quotes, day_iso, exchange, isin, symbol, high_str):
    if not isin or not high_str:
        return
    try:
        high_val = decimal.Decimal(high_str)
    except decimal.InvalidOperation:
        return
    if high_val <= 0:
        return
    key = (isin, exchange)
    existing = quotes.get(key)
    if existing is None or day_iso > existing["quotedOn"] or (
        day_iso == existing["quotedOn"] and high_val > decimal.Decimal(existing["high"])
    ):
        quotes[key] = {
            "isin": isin,
            "exchange": exchange,
            "symbol": symbol,
            "high": high_str,
            "quotedOn": day_iso,
        }


def main():
    if len(sys.argv) != 3:
        sys.exit("Usage: python3 -I docs/taxplanning-build/tools/w590_valuations_2018.py <repo> <dir>")
    repo, src_dir = sys.argv[1], sys.argv[2]

    quotes = {}
    sources = []

    for day in range(1, 32):
        d = datetime.date(2018, 1, day)
        day_iso = d.isoformat()
        dd = f"{day:02d}"

        nse_name = f"cm{dd}JAN2018bhav.csv.zip"
        nse_path = os.path.join(src_dir, nse_name)
        if os.path.isfile(nse_path):
            sources.append({"url": NSE_BASE_URL + nse_name, "sha256": sha256_file(nse_path)})
            for row in read_zip_rows(nse_path):
                if row.get("SERIES") in NSE_SERIES:
                    update_day(quotes, day_iso, "NSE", row.get("ISIN", ""), row.get("SYMBOL", ""), row.get("HIGH", ""))

        bse_name = f"EQ_ISINCODE_{dd}0118.zip"
        bse_path = os.path.join(src_dir, bse_name)
        if os.path.isfile(bse_path):
            sources.append({"url": BSE_BASE_URL + bse_name, "sha256": sha256_file(bse_path)})
            for row in read_zip_rows(bse_path):
                if row.get("SC_TYPE") in BSE_SC_TYPES:
                    update_day(
                        quotes, day_iso, "BSE", row.get("ISIN_CODE", ""), row.get("SC_CODE", ""), row.get("HIGH", "")
                    )

    ordered_quotes = [quotes[k] for k in sorted(quotes.keys())]
    out_path = os.path.join(repo, "backend/src/main/resources/data/portfolio/valuations-2018-01-31.json")
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    payload = {
        "valuedOn": VALUED_ON,
        "sources": sources,
        "quotes": ordered_quotes,
    }
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(payload, f, indent=2, ensure_ascii=False)
        f.write("\n")

    nse_quotes = [q for q in ordered_quotes if q["exchange"] == "NSE"]
    bse_quotes = [q for q in ordered_quotes if q["exchange"] == "BSE"]
    nse_walked = sum(1 for q in nse_quotes if q["quotedOn"] < VALUED_ON)
    bse_walked = sum(1 for q in bse_quotes if q["quotedOn"] < VALUED_ON)
    print(f"sources: {len(sources)}")
    print(f"NSE quotes: {len(nse_quotes)} (walked back: {nse_walked})")
    print(f"BSE quotes: {len(bse_quotes)} (walked back: {bse_walked})")
    print(f"total quotes: {len(ordered_quotes)} (walked back: {nse_walked + bse_walked})")
    for q in ordered_quotes:
        if q["isin"] == "INE009A01021":
            print("INFY:", q)


if __name__ == "__main__":
    main()

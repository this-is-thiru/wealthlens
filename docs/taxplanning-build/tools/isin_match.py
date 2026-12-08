"""Place an ISIN on each stored code that has none, from public lists, never by guess (W-533, D-1308).

Runbook §1.39's precheck lists the codes whose rows carry no ISIN; an ISIN names one code (V15), and a trade of a code with
none is refused after m1.27 (W-522). This reads a precheck output and three public lists -- NSE's equity list (EQUITY_L.csv),
NSE's ETF list (eq_etfseclist.csv), AMFI's scheme list (NAVAll.txt) -- and writes:
  aliases-<env>.json     §1.3's body, the placed codes only
  isin-report-<env>.txt  every code left unplaced and why, then every placed code with its source and first stored day,
                         for the owner's check against the tradebook

The lists give today's ISIN. A code whose ISIN changed after its first stored row needs the old one dated (§1.38); the
owner's split and ISIN-change query finds those, not this tool.

Usage: python3 -I isin_match.py <precheck.txt> <EQUITY_L.csv> <eq_etfseclist.csv> <NAVAll.txt> <out-dir> <env> [decisions.json]
decisions.json holds the owner's decisions: {"folds": {given-up code: kept code}, "renames": {old symbol: new symbol},
"given": {code: ISIN}}. A folded or renamed code is not placed; its kept code is.
"""
import collections
import csv
import io
import json
import os
import re
import sys

Lists = collections.namedtuple("Lists", "equity etf schemes")
Scheme = collections.namedtuple("Scheme", "name isin option")
Result = collections.namedtuple("Result", "placed unplaced folded renamed first_days")
GIVEN_SOURCE = "isin-decisions.json"

EQUITY_SOURCE = "NSE equity list"
ETF_SOURCE = "NSE ETF list"
SCHEME_SOURCE = "AMFI scheme list"
NO_MATCH = "no NSE symbol or AMFI scheme matches"
GROWTH_OPTIONS = ("GROWTH", "GROWTH OPTION")
PRECHECK_ROW = re.compile(r"^\s*(?:assets|transactions|trade_outcomes)\s*\|\s*(.+?)\s*\|\s*(\d{4}-\d{2}-\d{2})\s*\|")


def read_codes(precheck):
    """Each code in §1.39's output with the first day any of its rows is stored on."""
    codes = {}
    for line in precheck.split("\n"):
        row = PRECHECK_ROW.match(line)
        if row:
            code, day = row.group(1), row.group(2)
            codes[code] = min(day, codes.get(code, day))
    return codes


def read_symbols(listing):
    """Symbol to ISIN from an NSE list; the ISIN column is found by its header, which the two lists name differently."""
    rows = list(csv.reader(io.StringIO(listing)))
    isin_column = next(i for i, name in enumerate(rows[0]) if "ISIN" in name.upper())
    return {row[0].strip(): row[isin_column].strip() for row in rows[1:] if len(row) > isin_column}


def read_schemes(listing):
    """AMFI's Direct Plan schemes with their option. Rows naming no plan or option cannot be told apart, so are left out."""
    schemes = []
    for line in listing.split("\n"):
        fields = line.split(";")
        if len(fields) != 8 or not fields[0].strip().isdigit():
            continue
        plan, option = fields[4].strip().upper(), fields[5].strip().upper()
        if plan == "DIRECT PLAN" and option:
            schemes.append(Scheme(normalised(fields[3]), fields[1].strip(), option))
    return schemes


def normalised(name):
    """Upper case, punctuation as spaces, and the plan words cut off: a stored code names the plan its own way."""
    words = re.sub(r"[^A-Z0-9]+", " ", name.upper()).split()
    if "DIRECT" in words:
        words = words[:words.index("DIRECT")]
    elif words and len(words[-1]) < len("DIRECT") and "DIRECT".startswith(words[-1]):
        words = words[:-1]
    return " ".join(words)


def candidate(code, lists):
    """(isin, source) for one code, or (None, reason)."""
    equity, etf = lists.equity.get(code), lists.etf.get(code)
    if equity and etf:
        return None, "in both NSE lists (equity %s, ETF %s)" % (equity, etf)
    if equity or etf:
        return (equity, EQUITY_SOURCE) if equity else (etf, ETF_SOURCE)
    name = normalised(code)
    if not name:
        return None, NO_MATCH
    growth = [s for s in lists.schemes if s.option in GROWTH_OPTIONS]
    exact = [s for s in growth if s.name == name]
    found = exact or [s for s in growth if s.name.startswith(name)]
    if len(found) == 1:
        return found[0].isin, SCHEME_SOURCE if exact else SCHEME_SOURCE + ", by the name's start"
    if found:
        return None, "%d AMFI schemes match: %s" % (len(found), "; ".join("%s %s" % (s.name, s.isin) for s in found[:6]))
    other = [s for s in lists.schemes if s.name == name]
    if other:
        # Another option of the same scheme (Cumulative, IDCW) is only a candidate: which one was bought is the tradebook's
        return None, "no Growth option; other Direct options: %s" % "; ".join("%s %s" % (s.option, s.isin) for s in other)
    return None, NO_MATCH


def place(codes, lists, folds, renames=None, given=None):
    """Places what one source names uniquely; two codes finding one ISIN are left for a fold (§1.40), never chosen between.

    A code folded (§1.40) or renamed (a recorded NAME_OR_SYMBOL_CHANGE) is not placed: its rows move to the kept code, which is
    placed instead, from its first stored day or the given-up code's, whichever is earlier. An ISIN the owner gives is taken
    as given."""
    renames, given = renames or {}, given or {}
    folded = {code: kept for code, kept in folds.items() if code in codes}
    renamed = {code: kept for code, kept in renames.items() if code in codes}
    first_days = dict(codes)
    for code, kept in list(folded.items()) + list(renamed.items()):
        first_days[kept] = min(first_days.get(kept, codes[code]), codes[code])
    found, unplaced = {}, {}
    for code in sorted(first_days):
        if code in folded or code in renamed:
            continue
        isin, source = (given[code], GIVEN_SOURCE) if code in given else candidate(code, lists)
        if isin:
            found[code] = (isin, source)
        else:
            unplaced[code] = source
    by_isin = collections.defaultdict(list)
    for code, (isin, _) in found.items():
        by_isin[isin].append(code)
    placed = {}
    for code, (isin, source) in found.items():
        others = [other for other in by_isin[isin] if other != code]
        if others:
            unplaced[code] = "%s also found for %s: fold one into the other first (runbook §1.40)" % (isin, ", ".join(others))
        else:
            placed[code] = (isin, source)
    return Result(placed, unplaced, folded, renamed, first_days)


def aliases_json(result):
    """§1.3's POST body: an ISIN names no broker, and is open at both ends until §1.38 dates it."""
    aliases = [{"kind": "ISIN", "brokerName": None, "value": isin, "stockCode": code}
               for code, (isin, _) in sorted(result.placed.items())]
    return json.dumps({"aliases": aliases}, indent=1)


def report(result):
    lines = ["Unplaced (%d): place each from your tradebook, fold it, or remove it" % len(result.unplaced)]
    lines += ["  %s | first stored %s | %s" % (code, result.first_days[code], why) for code, why in sorted(result.unplaced.items())]
    lines += ["", "Renamed, not placed: record each NAME_OR_SYMBOL_CHANGE after the release (%d)" % len(result.renamed)]
    lines += ["  %s -> %s" % pair for pair in sorted(result.renamed.items())]
    lines += ["", "Folded, not placed: runbook §1.40 after the release (%d)" % len(result.folded)]
    lines += ["  %s -> %s" % pair for pair in sorted(result.folded.items())]
    lines += ["", "Placed (%d): check against your tradebook" % len(result.placed)]
    lines += ["  %s | %s | first stored %s | %s" % (code, isin, result.first_days[code], source)
              for code, (isin, source) in sorted(result.placed.items())]
    return "\n".join(lines) + "\n"


def read(path):
    with open(path, encoding="utf-8-sig") as text:
        return text.read()


def main(argv):
    precheck, equity, etf, amfi, out_dir, env = argv[1:7]
    decisions = json.loads(read(argv[7])) if len(argv) > 7 else {}
    codes = read_codes(read(precheck))
    lists = Lists(read_symbols(read(equity)), read_symbols(read(etf)), read_schemes(read(amfi)))
    result = place(codes, lists, decisions.get("folds", {}), decisions.get("renames", {}), decisions.get("given", {}))
    with open(os.path.join(out_dir, "aliases-%s.json" % env), "w") as out:
        out.write(aliases_json(result))
    with open(os.path.join(out_dir, "isin-report-%s.txt" % env), "w") as out:
        out.write(report(result))
    print("%s: %d codes, %d placed, %d unplaced, %d folded, %d renamed"
          % (env, len(codes), len(result.placed), len(result.unplaced), len(result.folded), len(result.renamed)))


if __name__ == "__main__":
    main(sys.argv)

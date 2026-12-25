#!/usr/bin/env python3
"""Compares the static data of several databases, and writes what one lacks (W-654).

Static data is what every account reads alike: instruments, their identifiers, fund figures, valuations, company events, the
exchanges' staged events and the rate cards. Each database is filled on its own, so nothing but this check keeps them the same.

  static_data.py export ENV_FILE OUT.json          reads one database (read-only); ENV_FILE holds DATABASE_URL, _USERNAME, _PASSWORD
  static_data.py compare A.json B.json ...         prints every difference; exit 1 if there is one
  static_data.py fill TARGET.json OUT_DIR OTHER... writes the request bodies that add what TARGET lacks and an OTHER has

A fact two databases state differently is printed and never filled: which one is right is the owner's to say. A company event is
compared but not filled; it is recorded through its own route.
"""
import json
import os
import re
import subprocess
import sys

AUDIT = {"id", "created_at", "created_by", "updated_at", "updated_by", "corporate_action_id", "promoted_action_id"}
SCHEMAS = ("portfolio", "corporate", "brokercharges")
KEYS = {
    "portfolio.instruments": ("stock_code",),
    "portfolio.instrument_aliases": ("kind", "broker_name", "value"),
    "portfolio.instrument_fund_shares": ("stock_code", "tax_year"),
    "portfolio.instrument_valuations": ("stock_code", "valued_on", "exchange"),
    "corporate.corporate_action": ("stock_code", "type", "record_date"),
    "corporate.staged_corporate_actions": ("source_exchange", "exchange_code", "ex_date", "raw_purpose"),
    "brokercharges.charge_catalogue": ("code",),
    "brokercharges.charge_instruments": ("isin", "stock_code", "plan_type", "start_date"),
    "brokercharges.charge_schedules": ("schedule_code", "start_date"),
}
EVENT_PARTS = {"legs": "corporate.corporate_action_legs", "demerger_stocks": "corporate.corporate_action_demerger_stocks"}
# Rows of one account. A table in neither list stops the export, so a new one is placed before it can drift unseen
ACCOUNT_TABLES = {
    "brokercharges.charge_account_billing_events", "brokercharges.charge_accounts", "brokercharges.user_charge_amounts",
    "brokercharges.user_charge_lines", "brokercharges.user_charges", "corporate.applied_corporate_actions",
    "corporate.lastly_performed_corporate_action", "portfolio.account_holders", "portfolio.assets",
    "portfolio.broker_import_starts", "portfolio.covered_periods", "portfolio.custody_transfer_lots",
    "portfolio.custody_transfers", "portfolio.held_trades", "portfolio.holding_corrections", "portfolio.pending_trades",
    "portfolio.profit_and_loss", "portfolio.security_movements", "portfolio.trade_amendments", "portfolio.trade_outcomes",
    "portfolio.transactions",
}
# Entered while trying the app, some with trades of their own: neither copied nor reported
TEST_CODES = {"A", "ASHOKLEYDUMMY", "DFFGGGGG", "INVESTMENT TRACKER", "STOCK_CODE"}


def connection(env_file):
    text = subprocess.run(["bash", "-c", 'set -a; . "$1" >/dev/null; printf "%s\\n%s\\n%s" "$DATABASE_URL" "$DATABASE_USERNAME" "$DATABASE_PASSWORD"',
                           "_", env_file], capture_output=True, text=True, check=True).stdout
    url, user, password = text.split("\n", 2)
    match = re.match(r"jdbc:postgresql://([^:/]+)(?::(\d+))?/([^?]+)(?:\?(.*))?$", url)
    if not match:
        sys.exit(f"STOP: {env_file} has no PostgreSQL DATABASE_URL")
    host, port, database, options = match.groups()
    # psql runs in a container, where the machine's own address has another name
    host = "host.docker.internal" if host in ("127.0.0.1", "localhost") else host
    ssl = re.search(r"sslmode=([a-z-]+)", options or "")
    return f"host={host} port={port or 5432} dbname={database} user={user}" + (f" sslmode={ssl.group(1)}" if ssl else ""), password


def export(env_file, out):
    conn, password = connection(env_file)

    def read(sql):
        run = subprocess.run(["docker", "run", "--rm", "-i", "-e", "PGPASSWORD", "-e", "PGOPTIONS=-c default_transaction_read_only=on",
                              "postgres:18", "psql", conn, "-At", "-v", "ON_ERROR_STOP=1"], input=sql, capture_output=True, text=True,
                             env={**os.environ, "PGPASSWORD": password})
        if run.returncode:
            sys.exit("STOP: the database could not be read: " + run.stderr.strip()[-300:])
        return run.stdout

    names = ", ".join(f"'{schema}'" for schema in SCHEMAS)
    found = set(read("SELECT table_schema || '.' || table_name FROM information_schema.tables WHERE table_type = 'BASE TABLE'"
                     f" AND table_schema IN ({names});").split())
    static = set(KEYS) | set(EVENT_PARTS.values())
    unplaced = found - static - ACCOUNT_TABLES
    if unplaced or static - found:
        sys.exit(f"STOP: tables not placed as static or an account's: {sorted(unplaced)}; not found: {sorted(static - found)}")
    tables = sorted(static)
    lines = read("".join(f"SELECT coalesce(json_agg(to_jsonb(t)), '[]')::jsonb FROM {table} t;\n" for table in tables)).splitlines()
    rows = dict(zip(tables, (json.loads(line) for line in lines), strict=True))
    with open(out, "w") as file:
        json.dump(rows, file)
    print(f"{out}: " + ", ".join(f"{table.split('.')[1]} {len(rows[table])}" for table in tables))


def facts(row):
    kept = {column: value for column, value in row.items() if column not in AUDIT}
    if "confirmed_at" in kept:
        kept["confirmed_at"] = kept["confirmed_at"] is not None
    return kept


def keyed(rows):
    """Every static row by table and key; a company event carries its legs and demerged stocks."""
    result = {}
    for table, columns in KEYS.items():
        result[table] = {}
        for row in rows[table]:
            if row.get("stock_code") in TEST_CODES:
                continue
            fact = facts(row)
            if table == "corporate.corporate_action":
                for part, source in EVENT_PARTS.items():
                    fact[part] = sorted((facts(child) for child in rows[source] if child["corporate_action_id"] == row["id"]),
                                        key=lambda child: json.dumps(child, sort_keys=True))
            key = tuple(row[column] for column in columns)
            if key in result[table]:
                sys.exit(f"STOP: {table} holds {key} twice")
            result[table][key] = fact
    return result


def differences(databases):
    """(table, key, what differs) for each row not the same in every database, given as {name: keyed rows}."""
    found = []
    for table in KEYS:
        for key in sorted(set().union(*(rows[table] for rows in databases.values())), key=str):
            have = {name: rows[table][key] for name, rows in databases.items() if key in rows[table]}
            missing = [name for name in databases if name not in have]
            columns = sorted({column for fact in have.values() for column in fact
                              if any(fact.get(column) != other.get(column) for other in have.values())})
            if missing or columns:
                found.append((table, key, {"missing on": missing} if missing else {},
                              {column: {name: fact.get(column) for name, fact in have.items()} for column in columns}))
    return found


def compare(paths):
    databases = {os.path.basename(path).removesuffix(".json"): load(path) for path in paths}
    found = differences(databases)
    for table, key, missing, columns in found:
        print(f"{table} {key}: {json.dumps({**missing, **columns}, ensure_ascii=False)}")
    print(f"static data: {len(found)} differences between {', '.join(databases)}")
    return 1 if found else 0


def fill_bodies(target, others):
    """The request bodies that add what target lacks, and the rows of the others that contradict it or one another."""
    clashes = []
    lacking = {}
    for table in KEYS:
        lacking[table] = {}
        for rows in others:
            for key, fact in rows[table].items():
                known = target[table].get(key) or lacking[table].get(key)
                if known is None:
                    lacking[table][key] = fact
                elif known != fact:
                    clashes.append((table, key))
    instruments = {**{key[0]: fact for key, fact in lacking["portfolio.instruments"].items()},
                   **{key[0]: fact for key, fact in target["portfolio.instruments"].items()}}
    identifiers = {}
    for fact in lacking["portfolio.instrument_aliases"].values():
        identifiers.setdefault(fact["stock_code"], []).append({"kind": fact["kind"], "brokerName": fact["broker_name"],
                                                               "value": fact["value"], "validFrom": fact["valid_from"],
                                                               "validTo": fact["valid_to"]})
    codes = sorted({key[0] for key in lacking["portfolio.instruments"]} | set(identifiers))
    confirmable = [code for code in codes if instruments[code]["kind"] is not None]
    clashes += [("portfolio.instruments", (code,)) for code in codes if code not in confirmable]
    bodies = {
        "confirmations": {"instruments": [{"stockCode": code, "name": instruments[code]["name"], "kind": instruments[code]["kind"],
                                           "category": instruments[code]["category"], "identifiers": identifiers.get(code, [])}
                                          for code in confirmable]},
        "fund-shares": {"funds": [{"stockCode": fact["stock_code"], "taxYear": fact["tax_year"],
                                   "listedEquityBasisPoints": fact["listed_equity_basis_points"],
                                   "debtAndMoneyMarketBasisPoints": fact["debt_and_money_market_basis_points"],
                                   "exchangeTradedFundUnitsBasisPoints": fact["exchange_traded_fund_units_basis_points"],
                                   "exchangeTradedFundEquityBasisPoints": fact["exchange_traded_fund_equity_basis_points"],
                                   "debtFundUnitsBasisPoints": fact["debt_fund_units_basis_points"]}
                                  for fact in lacking["portfolio.instrument_fund_shares"].values()]},
        "valuations": {"valuations": [{"stockCode": fact["stock_code"], "valuedOn": fact["valued_on"],
                                       "valuePerUnitRupees": fact["value_per_unit_rupees"], "basis": fact["basis"],
                                       "exchange": fact["exchange"], "quotedOn": fact["quoted_on"]}
                                      for fact in lacking["portfolio.instrument_valuations"].values()]},
    }
    unfilled = [table for table in KEYS if lacking[table] and table.split(".")[1] not in
                ("instruments", "instrument_aliases", "instrument_fund_shares", "instrument_valuations")]
    return bodies, sorted(set(clashes), key=str), unfilled


def fill(target_path, out_dir, other_paths):
    bodies, clashes, unfilled = fill_bodies(load(target_path), [load(path) for path in other_paths])
    os.makedirs(out_dir, exist_ok=True)
    for name, body in bodies.items():
        with open(os.path.join(out_dir, name + ".json"), "w") as file:
            json.dump(body, file, indent=1, ensure_ascii=False)
        print(f"{name}: {len(next(iter(body.values())))}")
    for table, key in clashes:
        print(f"not filled, stated differently or unconfirmed: {table} {key}")
    for table in unfilled:
        print(f"not filled, no route here: {table}")
    return 1 if clashes or unfilled else 0


def load(path):
    with open(path) as file:
        return keyed(json.load(file))


if __name__ == "__main__":
    command, arguments = (sys.argv[1] if len(sys.argv) > 1 else ""), sys.argv[2:]
    if command == "export" and len(arguments) == 2:
        export(*arguments)
    elif command == "compare" and len(arguments) >= 2:
        sys.exit(compare(arguments))
    elif command == "fill" and len(arguments) >= 3:
        sys.exit(fill(arguments[0], arguments[1], arguments[2:]))
    else:
        sys.exit(__doc__)

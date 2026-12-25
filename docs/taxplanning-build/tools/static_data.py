#!/usr/bin/env python3
"""Compares the static data of several databases, and writes what one lacks (W-654).

Static data is what every account reads alike: instruments, their identifiers, fund figures, valuations, company events, the
exchanges' staged events and the rate cards. Each database is filled on its own, so nothing but this check keeps them the same.

  static_data.py export ENV_FILE OUT.json          reads one database (read-only); ENV_FILE holds DATABASE_URL, _USERNAME, _PASSWORD
  static_data.py compare A.json B.json ...         prints every difference; exit 1 if there is one
  static_data.py check ENV_DIR NAME...             exports each ENV_DIR/NAME.env to ENV_DIR/static/NAME.json, then compares them
  static_data.py fill TARGET.json OUT_DIR OTHER... writes the request bodies that add what TARGET lacks and an OTHER has
  static_data.py correct TARGET.json OUT_DIR RIGHT.json
                                                   writes RIGHT's facts for each company event TARGET states differently, one file
                                                   per event, named by TARGET's id for it

A fact two databases state differently is printed and never filled: which one is right is the owner's to say, and for a company
event `correct` takes it from the database the owner names. Nothing here writes to a database.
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
EVENTS = "corporate.corporate_action"
# The event's columns its route takes by the same name; the demerger's own are nested in the request
EVENT_FACTS = ("stock_code", "stock_name", "to_stock_code", "to_stock_name", "to_isin", "type", "asset_type", "description", "action_price",
               "ratio", "priority", "ex_date", "record_date", "allotment_date", "announcement_date", "window_opens", "window_closes",
               "window_settles")
DEMERGER_FACTS = ("demerger_ratio", "demerger_price_ratio", "main_stock_code", "main_stock_name")
LEG_FACTS = ("kind", "target_stock_code", "target_stock_name", "target_isin", "ratio", "cost_share_percent", "credited_on", "cash_per_unit",
             "face_value_to", "call_amount", "call_due_date", "lapse_date")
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


def request(fact, columns):
    return {re.sub("_(.)", lambda letter: letter.group(1).upper(), column): fact.get(column) for column in columns
            if fact.get(column) is not None}


def event_body(fact):
    """The request that records this event, as POST and PUT /api/v1/admin/corporate-actions take it."""
    body = request(fact, EVENT_FACTS)
    if fact["demerger_stocks"]:
        body["demergerDetail"] = {**request(fact, DEMERGER_FACTS), "demergerStocks": [
            request(stock, ("stock_code", "stock_name", "isin")) for stock in fact["demerger_stocks"]]}
    if fact["legs"]:
        body["legs"] = [request(leg, LEG_FACTS) for leg in sorted(fact["legs"], key=lambda leg: leg["leg_index"])]
    return body


def missing_events(target, others, lacking):
    """The events to record, and those that may be one target already holds under another record date: sent, they would be there twice."""
    held = target[EVENTS]
    doubtful = [key for key in lacking if any(
        own[:2] == key[:2] and any(key in rows[EVENTS] and own not in rows[EVENTS] for rows in others) for own in held)]
    return [event_body(fact) for key, fact in sorted(lacking.items()) if key not in doubtful], [(EVENTS, key) for key in doubtful]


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
    events, doubtful = missing_events(target, others, {key: fact for key, fact in lacking[EVENTS].items() if (EVENTS, key) not in clashes})
    clashes += doubtful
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
        "events": {"events": events},
    }
    unfilled = [table for table in KEYS if lacking[table] and table.split(".")[1] not in
                ("instruments", "instrument_aliases", "instrument_fund_shares", "instrument_valuations", "corporate_action")]
    return bodies, sorted(set(clashes), key=str), unfilled


def fill(target_path, out_dir, other_paths):
    bodies, clashes, unfilled = fill_bodies(load(target_path), [load(path) for path in other_paths])
    events = bodies.pop("events")["events"]
    for name, body in bodies.items():
        write(out_dir, name, body)
        print(f"{name}: {len(next(iter(body.values())))}")
    # The route records one event a call
    write_each(os.path.join(out_dir, "events"), {f"{number:03d}": body for number, body in enumerate(events, 1)})
    print(f"events: {len(events)}")
    for table, key in clashes:
        print(f"not filled, stated differently or unconfirmed: {table} {key}")
    for table in unfilled:
        print(f"not filled, no route here: {table}")
    return 1 if clashes or unfilled else 0


def corrections(target_rows, right):
    """For each event both hold and state differently, target's id for it and right's facts."""
    target = keyed(target_rows)[EVENTS]
    ids = {tuple(row[column] for column in KEYS[EVENTS]): row["id"] for row in target_rows[EVENTS]}
    return {ids[key]: event_body(fact) for key, fact in right[EVENTS].items() if key in target and target[key] != fact}


def correct(target_path, out_dir, right_path):
    with open(target_path) as file:
        bodies = corrections(json.load(file), load(right_path))
    write_each(os.path.join(out_dir, "corrections"), bodies)
    for event_id, body in bodies.items():
        print(f"{event_id}: {body['type']} on {body['stockCode']}, record date {body['recordDate']}")
    print(f"corrections: {len(bodies)}")


def check(env_dir, names):
    out_dir = os.path.join(env_dir, "static")
    os.makedirs(out_dir, exist_ok=True)
    paths = [os.path.join(out_dir, name + ".json") for name in names]
    for name, path in zip(names, paths, strict=True):
        export(os.path.join(env_dir, name + ".env"), path)
    return compare(paths)


def write(out_dir, name, body):
    os.makedirs(out_dir, exist_ok=True)
    with open(os.path.join(out_dir, name + ".json"), "w") as file:
        json.dump(body, file, indent=1, ensure_ascii=False)


def write_each(out_dir, bodies):
    """One file a body, and none left from an earlier run, which would be sent again."""
    if os.path.isdir(out_dir):
        for old in os.listdir(out_dir):
            if old.endswith(".json"):
                os.remove(os.path.join(out_dir, old))
    for name, body in bodies.items():
        write(out_dir, name, body)


def load(path):
    with open(path) as file:
        return keyed(json.load(file))


if __name__ == "__main__":
    command, arguments = (sys.argv[1] if len(sys.argv) > 1 else ""), sys.argv[2:]
    if command == "export" and len(arguments) == 2:
        export(*arguments)
    elif command == "compare" and len(arguments) >= 2:
        sys.exit(compare(arguments))
    elif command == "check" and len(arguments) >= 3:
        sys.exit(check(arguments[0], arguments[1:]))
    elif command == "correct" and len(arguments) == 3:
        correct(*arguments)
    elif command == "fill" and len(arguments) >= 3:
        sys.exit(fill(arguments[0], arguments[1], arguments[2:]))
    else:
        sys.exit(__doc__)

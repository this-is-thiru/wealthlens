"""Tests for static_data (W-654). Run: python3 -I docs/taxplanning-build/tools/static_data_test.py"""
import copy
import os
import sys
import tempfile
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import static_data  # noqa: E402

AUDIT = {"id": "1", "created_at": "2026-01-01", "created_by": "x", "updated_at": "2026-01-01", "updated_by": "x"}


def rows():
    result = {table: [] for table in [*static_data.KEYS, *static_data.EVENT_PARTS.values()]}
    result["portfolio.instruments"] = [{**AUDIT, "stock_code": "ONE", "name": "One Limited", "kind": "COMPANY_SHARE", "category": None,
                                        "confirmed_at": "2026-01-01"}]
    result["portfolio.instrument_aliases"] = [{**AUDIT, "kind": "ISIN", "broker_name": None, "value": "INE000A01011", "stock_code": "ONE",
                                               "valid_from": None, "valid_to": None}]
    result["corporate.corporate_action"] = [{**AUDIT, "stock_code": "ONE", "type": "BONUS", "record_date": "2025-01-01", "ratio": "1:1"}]
    result["corporate.corporate_action_legs"] = [{**AUDIT, "corporate_action_id": "1", "leg_index": 0, "ratio": "1:1"}]
    return result


def fund(code, equity):
    return {**AUDIT, "stock_code": code, "tax_year": "2025-2026", "listed_equity_basis_points": equity,
            "debt_and_money_market_basis_points": 0, "exchange_traded_fund_units_basis_points": 0,
            "exchange_traded_fund_equity_basis_points": 0, "debt_fund_units_basis_points": 0}


class StaticDataTest(unittest.TestCase):

    def differences(self, one, other):
        return static_data.differences({"one": static_data.keyed(one), "other": static_data.keyed(other)})

    def test_rows_differing_only_in_id_and_audit_are_the_same(self):
        other = copy.deepcopy(rows())
        other["corporate.corporate_action"][0].update(id="9", created_by="y")
        other["corporate.corporate_action_legs"][0].update(id="8", corporate_action_id="9")
        self.assertEqual([], self.differences(rows(), other))

    def test_a_leg_missing_on_one_is_a_difference_of_its_event(self):
        other = rows()
        other["corporate.corporate_action_legs"] = []
        [(table, key, missing, columns)] = self.differences(rows(), other)
        self.assertEqual(("corporate.corporate_action", ("ONE", "BONUS", "2025-01-01"), {}), (table, key, missing))
        self.assertEqual(["legs"], list(columns))

    def test_a_row_missing_on_one_names_the_database(self):
        other = rows()
        other["portfolio.instrument_fund_shares"] = [fund("ONE", 9990)]
        [(_, key, missing, _)] = self.differences(rows(), other)
        self.assertEqual((("ONE", "2025-2026"), {"missing on": ["one"]}), (key, missing))

    def test_a_test_code_is_not_reported(self):
        other = rows()
        other["portfolio.instruments"].append({**AUDIT, "stock_code": "STOCK_CODE", "name": "Stock Name", "kind": None, "confirmed_at": None})
        self.assertEqual([], self.differences(rows(), other))

    def test_a_key_held_twice_stops(self):
        twice = rows()
        twice["portfolio.instruments"] *= 2
        with self.assertRaises(SystemExit):
            static_data.keyed(twice)

    def test_fill_adds_the_missing_instrument_with_its_identifier_and_figure(self):
        other = rows()
        other["portfolio.instruments"].append({**other["portfolio.instruments"][0], "stock_code": "TWO", "name": "Two Limited"})
        other["portfolio.instrument_aliases"].append({**other["portfolio.instrument_aliases"][0], "value": "INE000B01010", "stock_code": "TWO"})
        other["portfolio.instrument_fund_shares"] = [fund("TWO", 9990)]
        bodies, clashes, unfilled = static_data.fill_bodies(static_data.keyed(rows()), [static_data.keyed(other)])
        self.assertEqual([{"stockCode": "TWO", "name": "Two Limited", "kind": "COMPANY_SHARE", "category": None, "identifiers": [
            {"kind": "ISIN", "brokerName": None, "value": "INE000B01010", "validFrom": None, "validTo": None}]}],
            bodies["confirmations"]["instruments"])
        self.assertEqual([("TWO", 9990)], [(row["stockCode"], row["listedEquityBasisPoints"]) for row in bodies["fund-shares"]["funds"]])
        self.assertEqual(([], []), (clashes, unfilled))

    def test_fill_names_a_figure_stated_differently_and_never_sends_it(self):
        one, other = rows(), rows()
        one["portfolio.instrument_fund_shares"] = [fund("ONE", 9990)]
        other["portfolio.instrument_fund_shares"] = [fund("ONE", 9000)]
        bodies, clashes, _ = static_data.fill_bodies(static_data.keyed(one), [static_data.keyed(other)])
        self.assertEqual([], bodies["fund-shares"]["funds"])
        self.assertEqual([("portfolio.instrument_fund_shares", ("ONE", "2025-2026"))], clashes)

    def fill(self, one, other):
        bodies, clashes, unfilled = static_data.fill_bodies(static_data.keyed(one), [static_data.keyed(other)])
        self.assertEqual([], unfilled)
        return bodies["events"]["events"], clashes

    def test_fill_writes_a_missing_company_event_as_its_route_takes_it(self):
        one, other = rows(), rows()
        one["corporate.corporate_action"] = []
        other["corporate.corporate_action"][0].update(type="DEMERGER", ratio=None, demerger_ratio="1:1", demerger_price_ratio="80:20",
                                                      main_stock_code="ONE", priority=0)
        other["corporate.corporate_action_demerger_stocks"] = [{"corporate_action_id": "1", "stock_code": "TWO", "stock_name": "Two", "isin": None}]
        other["corporate.corporate_action_legs"] = [
            {**AUDIT, "corporate_action_id": "1", "leg_index": 1, "kind": "TO_INSTRUMENT", "ratio": "1:1", "cost_share_percent": 20},
            {**AUDIT, "corporate_action_id": "1", "leg_index": 0, "kind": "TO_INSTRUMENT", "ratio": None, "cost_share_percent": 80}]
        self.assertEqual(([{"stockCode": "ONE", "type": "DEMERGER", "recordDate": "2025-01-01", "priority": 0,
                            "demergerDetail": {"demergerRatio": "1:1", "demergerPriceRatio": "80:20", "mainStockCode": "ONE",
                                               "demergerStocks": [{"stockCode": "TWO", "stockName": "Two"}]},
                            "legs": [{"kind": "TO_INSTRUMENT", "costSharePercent": 80},
                                     {"kind": "TO_INSTRUMENT", "ratio": "1:1", "costSharePercent": 20}]}], []), self.fill(one, other))

    def test_fill_names_an_event_dated_differently_and_never_sends_it_again(self):
        other = rows()
        other["corporate.corporate_action"][0]["record_date"] = "2025-01-02"
        self.assertEqual(([], [("corporate.corporate_action", ("ONE", "BONUS", "2025-01-02"))]), self.fill(rows(), other))

    def test_fill_sends_a_later_event_of_a_kind_both_already_hold(self):
        other = rows()
        other["corporate.corporate_action"].append({**other["corporate.corporate_action"][0], "id": "2", "record_date": "2026-01-01"})
        events, clashes = self.fill(rows(), other)
        self.assertEqual((["2026-01-01"], []), ([event["recordDate"] for event in events], clashes))

    def test_correct_writes_the_right_facts_under_the_targets_own_id(self):
        target, right = rows(), rows()
        target["corporate.corporate_action"][0].update(id="9", ratio="2:1")
        target["corporate.corporate_action_legs"][0]["corporate_action_id"] = "9"
        self.assertEqual({"9": {"stockCode": "ONE", "type": "BONUS", "recordDate": "2025-01-01", "ratio": "1:1", "legs": [{"ratio": "1:1"}]}},
                         static_data.corrections(target, static_data.keyed(right)))
        self.assertEqual({}, static_data.corrections(rows(), static_data.keyed(right)))

    def test_a_second_run_leaves_no_file_of_the_first(self):
        with tempfile.TemporaryDirectory() as out_dir:
            static_data.write_each(out_dir, {"001": {}, "002": {}})
            static_data.write_each(out_dir, {"001": {}})
            self.assertEqual(["001.json"], os.listdir(out_dir))


if __name__ == "__main__":
    unittest.main()

"""Tests for isin_match (W-533). Run: python3 -I docs/taxplanning-build/tools/isin_match_test.py"""
import json
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import isin_match  # noqa: E402

EQUITY = ("SYMBOL,NAME OF COMPANY, SERIES, DATE OF LISTING, PAID UP VALUE, MARKET LOT, ISIN NUMBER, FACE VALUE\n"
          "HDFCBANK,HDFC Bank Limited,EQ,08-NOV-1995,1,1,INE040A01034,1\n"
          "TWICE,Twice Listed Limited,EQ,01-JAN-2000,10,1,INE000A01011,10\n")
ETF = ("Symbol,Underlying Asset,SecurityName,DateofListing,MarketLot,ISINNumber,FaceValue,ETF Underlying,Underlying Key\n"
       "NIFTYBEES,Nifty 50,NIPINDETFNIFTYBEES,08-Jan-02,1,INF204KB14I2,1,EQUITY,Nifty 50\n"
       "TWICE,Nifty 50,TWICEETF,08-Jan-02,1,INF000A01019,1,EQUITY,Nifty 50\n")
AMFI = ("Scheme Code;ISIN Div Payout/ ISIN Growth;ISIN Div Reinvestment;Scheme Name;Plan;Option;Net Asset Value;Date\n"
        " \n"
        "Open Ended Schemes(Equity Scheme - Flexi Cap Fund)\n"
        " \n"
        "122639;INF879O01027;-;Parag Parikh Flexi Cap Fund;Direct Plan;Growth Option;90.1;08-Dec-2026\n"
        "122640;INF879O01035;INF879O01043;Parag Parikh Flexi Cap Fund;Direct Plan;IDCW Option;30.1;08-Dec-2026\n"
        "122641;INF879O01050;-;Parag Parikh Flexi Cap Fund;Regular Plan;Growth Option;80.1;08-Dec-2026\n"
        "120001;INF109K01Z48;-;ICICI Prudential Nifty IT Index Fund;Direct Plan;Growth Option;12.1;08-Dec-2026\n"
        "120002;INF109K01Z55;-;ICICI Prudential Nifty IT Index Fund Two;Direct Plan;Growth Option;12.1;08-Dec-2026\n"
        "120620;INF109K012M7;-;ICICI Prudential Nifty 50 Index Fund;Direct Plan;Cumulative;274.6;08-Dec-2026\n")
PRECHECK = ("1.38: codes holding more than one ISIN\n"
            "1.39: security rows whose code has no ISIN registered\n"
            " rows_of | stock_code | first_day | last_day | rows\n"
            "---------+------------+-----------+----------+------\n"
            " assets         | HDFCBANK   | 2024-01-19 | 2025-08-28 |    5\n"
            " transactions   | HDFCBANK   | 2023-07-19 | 2025-08-28 |   14\n"
            " transactions   | PARAG PARIKH FLEXI CAP FUND - DIRECT PLAN | 2025-07-10 | 2025-12-02 | 3\n"
            "(3 rows)\n")


def lists():
    return isin_match.Lists(isin_match.read_symbols(EQUITY), isin_match.read_symbols(ETF), isin_match.read_schemes(AMFI))


class IsinMatchTest(unittest.TestCase):

    def test_read_codes_whenAPrecheckFile_givesEachCodeWithItsFirstDay(self):
        # Given / When
        codes = isin_match.read_codes(PRECHECK)

        # Then -- HDFCBANK's first stored day is the earlier of its two tables'
        self.assertEqual(codes, {"HDFCBANK": "2023-07-19", "PARAG PARIKH FLEXI CAP FUND - DIRECT PLAN": "2025-07-10"})

    def test_place_whenASymbolIsInTheEquityList_takesItsIsin(self):
        # When
        result = isin_match.place({"HDFCBANK": "2023-07-19"}, lists(), {})

        # Then
        self.assertEqual(result.placed, {"HDFCBANK": ("INE040A01034", "NSE equity list")})
        self.assertEqual(result.unplaced, {})

    def test_place_whenASymbolIsInTheEtfList_takesItsIsin(self):
        # When
        result = isin_match.place({"NIFTYBEES": "2024-09-06"}, lists(), {})

        # Then
        self.assertEqual(result.placed, {"NIFTYBEES": ("INF204KB14I2", "NSE ETF list")})

    def test_place_whenASymbolIsInBothLists_leavesItUnplaced(self):
        # When
        result = isin_match.place({"TWICE": "2024-01-01"}, lists(), {})

        # Then
        self.assertEqual(result.placed, {})
        self.assertIn("both NSE lists", result.unplaced["TWICE"])

    def test_place_whenOneDirectGrowthSchemeHasTheName_takesItsIsin(self):
        # When -- the Direct Plan, Growth Option row; not IDCW, not Regular
        result = isin_match.place({"PARAG PARIKH FLEXI CAP FUND - DIRECT PLAN": "2025-07-10"}, lists(), {})

        # Then
        self.assertEqual(result.placed, {"PARAG PARIKH FLEXI CAP FUND - DIRECT PLAN": ("INF879O01027", "AMFI scheme list")})

    def test_place_whenATruncatedNameStartsTwoSchemes_leavesItUnplacedNamingBoth(self):
        # When
        result = isin_match.place({"ICICI PRUDENTIAL NIFTY IT INDE": "2023-11-28"}, lists(), {})

        # Then
        self.assertEqual(result.placed, {})
        reason = result.unplaced["ICICI PRUDENTIAL NIFTY IT INDE"]
        self.assertIn("INF109K01Z48", reason)
        self.assertIn("INF109K01Z55", reason)

    def test_place_whenTheSchemeHasNoGrowthOption_leavesItUnplacedNamingTheOthers(self):
        # When
        result = isin_match.place({"ICICI PRUDENTIAL NIFTY 50 INDEX FUND - DIRECT PLAN": "2025-07-18"}, lists(), {})

        # Then -- Cumulative may be what was bought, but that is the tradebook's to say
        self.assertEqual(result.placed, {})
        self.assertEqual(result.unplaced["ICICI PRUDENTIAL NIFTY 50 INDEX FUND - DIRECT PLAN"],
                         "no Growth option; other Direct options: CUMULATIVE INF109K012M7")

    def test_place_whenNothingMatches_leavesItUnplaced(self):
        # When
        result = isin_match.place({"DFFGGGGG": "2026-06-08"}, lists(), {})

        # Then
        self.assertEqual(result.unplaced, {"DFFGGGGG": "no NSE symbol or AMFI scheme matches"})

    def test_place_whenTwoCodesFindOneIsinAndNoFoldIsGiven_leavesBothUnplaced(self):
        # Given -- the full name and a short code of one fund
        codes = {"PARAG PARIKH FLEXI CAP FUND - DIRECT PLAN": "2025-07-10", "PARAG PARIKH FLEXI CAP FUND": "2025-01-01"}

        # When
        result = isin_match.place(codes, lists(), {})

        # Then -- an ISIN names one code (V15): fold one into the other first (runbook §1.40)
        self.assertEqual(result.placed, {})
        self.assertEqual(set(result.unplaced), set(codes))
        self.assertTrue(all("fold" in reason for reason in result.unplaced.values()))

    def test_place_whenAFoldIsGiven_placesTheIsinOnTheKeptCodeOnly(self):
        # Given
        codes = {"PARAG PARIKH FLEXI CAP FUND - DIRECT PLAN": "2025-07-10", "PARAG PARIKH FLEXI CAP FUND": "2025-01-01"}
        folds = {"PARAG PARIKH FLEXI CAP FUND": "PARAG PARIKH FLEXI CAP FUND - DIRECT PLAN"}

        # When
        result = isin_match.place(codes, lists(), folds)

        # Then
        self.assertEqual(result.placed, {"PARAG PARIKH FLEXI CAP FUND - DIRECT PLAN": ("INF879O01027", "AMFI scheme list")})
        self.assertEqual(result.folded, {"PARAG PARIKH FLEXI CAP FUND": "PARAG PARIKH FLEXI CAP FUND - DIRECT PLAN"})

    def test_place_whenAFoldKeepsACodeNotStored_placesTheKeptCode(self):
        # Given -- a symbol NSE has since renamed; the kept code holds no row yet
        renames = {"OLDSYMBOL": "HDFCBANK"}

        # When
        result = isin_match.place({"OLDSYMBOL": "2023-01-02"}, lists(), {}, renames=renames)

        # Then -- the kept code is placed from its own symbol, first stored on the given-up code's first day
        self.assertEqual(result.placed, {"HDFCBANK": ("INE040A01034", "NSE equity list")})
        self.assertEqual(result.renamed, {"OLDSYMBOL": "HDFCBANK"})
        self.assertEqual(result.first_days["HDFCBANK"], "2023-01-02")

    def test_place_whenAnIsinIsGiven_placesItAsGiven(self):
        # Given -- a short code no list can read; the owner named its scheme
        given = {"NIFT_BANK_NAVI": "INF959L01FT4"}

        # When
        result = isin_match.place({"NIFT_BANK_NAVI": "2023-09-12"}, lists(), {}, given=given)

        # Then
        self.assertEqual(result.placed, {"NIFT_BANK_NAVI": ("INF959L01FT4", "isin-decisions.json")})

    def test_aliases_whenCodesArePlaced_writesRunbookOneThreesShape(self):
        # Given
        result = isin_match.place({"HDFCBANK": "2023-07-19"}, lists(), {})

        # When
        body = json.loads(isin_match.aliases_json(result))

        # Then -- §1.3: {"aliases": [{"kind": "ISIN", "brokerName": null, "value": ..., "stockCode": ...}]}
        self.assertEqual(body, {"aliases": [{"kind": "ISIN", "brokerName": None, "value": "INE040A01034", "stockCode": "HDFCBANK"}]})


if __name__ == "__main__":
    unittest.main()

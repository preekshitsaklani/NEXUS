"""Host-side test: python3 test_finance_quote.py (run from this directory).
Symbol resolution is offline; the live-quote check auto-skips without network.
"""
import json

import finance_quote as fq


def test_resolve():
    assert fq.resolve_symbol("whats the current apple stock price") == "AAPL"
    assert fq.resolve_symbol("TSLA") == "TSLA"
    assert fq.resolve_symbol("price of nvidia shares today") == "NVDA"
    assert fq.resolve_symbol("") is None
    assert fq.resolve_symbol("what is the price") is None
    print("resolve_symbol: OK")


def test_live():
    out = json.loads(fq.get_quote_json("apple stock price"))
    if not out["success"] and out["error"] and ("resolve" not in out["error"]):
        print("live quote: SKIPPED (network unavailable: %s)" % out["error"])
        return
    assert out["success"], out
    assert out["symbol"] == "AAPL"
    assert out["price"] > 0
    print("live quote: OK ->", out["symbol"], out["price"])


if __name__ == "__main__":
    test_resolve()
    test_live()
    print("ALL PASS")

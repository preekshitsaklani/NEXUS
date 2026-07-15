"""Live stock quotes via Yahoo Finance's public chart endpoint (no API key).

v1 resolves common company names through a small alias map and otherwise
passes the token through as a ticker. (Stooq's CSV endpoint, the original
plan, returns 404s as of 2026-07 — Yahoo's chart API replaced it.)
"""
import json
import re
from datetime import datetime, timezone

import requests

_UA = {"User-Agent": "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36"}

_ALIASES = {
    "apple": "AAPL", "microsoft": "MSFT", "google": "GOOGL", "alphabet": "GOOGL",
    "amazon": "AMZN", "tesla": "TSLA", "meta": "META", "facebook": "META",
    "nvidia": "NVDA", "netflix": "NFLX", "intel": "INTC", "amd": "AMD",
    "ibm": "IBM", "oracle": "ORCL", "adobe": "ADBE", "salesforce": "CRM",
    "uber": "UBER", "airbnb": "ABNB", "disney": "DIS", "nike": "NKE",
    "coca cola": "KO", "coca-cola": "KO", "pepsi": "PEP", "mcdonalds": "MCD",
    "walmart": "WMT", "boeing": "BA", "berkshire": "BRK-B", "jpmorgan": "JPM",
    "visa": "V", "mastercard": "MA", "paypal": "PYPL", "qualcomm": "QCOM",
    "broadcom": "AVGO", "spotify": "SPOT",
}

_NOISE = re.compile(
    r"\b(what|whats|what's|is|are|the|current|latest|today|todays|today's|of|"
    r"stock|share|shares|price|quote|value|for|me|tell|show|give|please|now)\b",
    re.IGNORECASE,
)


def resolve_symbol(query):
    """Company name / ticker / noisy question -> ticker symbol or None."""
    q = (query or "").strip().lower()
    if not q:
        return None
    for name, sym in _ALIASES.items():
        if name in q:
            return sym
    cleaned = _NOISE.sub(" ", q)
    tokens = [t for t in re.split(r"[^a-z0-9.\-]+", cleaned) if t]
    if not tokens:
        return None
    candidate = tokens[0].upper()
    if re.fullmatch(r"[A-Z][A-Z0-9.\-]{0,9}", candidate):
        return candidate
    return None


def get_quote_json(query):
    try:
        symbol = resolve_symbol(query)
        if not symbol:
            return json.dumps({
                "success": False, "symbol": None, "name": None, "price": None,
                "currency": "USD", "as_of": None,
                "error": "could not resolve a ticker symbol from: %s" % query,
            })
        url = ("https://query1.finance.yahoo.com/v8/finance/chart/%s"
               "?interval=1d&range=1d" % symbol)
        resp = requests.get(url, headers=_UA, timeout=8)
        resp.raise_for_status()
        meta = resp.json()["chart"]["result"][0]["meta"]
        price = meta.get("regularMarketPrice")
        if price is None:
            return json.dumps({
                "success": False, "symbol": symbol, "name": None, "price": None,
                "currency": "USD", "as_of": None,
                "error": "no data for symbol %s" % symbol,
            })
        ts = meta.get("regularMarketTime")
        as_of = (datetime.fromtimestamp(ts, tz=timezone.utc)
                 .strftime("%Y-%m-%d %H:%M UTC")) if ts else None
        return json.dumps({
            "success": True,
            "symbol": meta.get("symbol", symbol),
            "name": meta.get("longName") or meta.get("shortName") or symbol,
            "price": float(price),
            "currency": meta.get("currency", "USD"),
            "as_of": as_of,
            "error": None,
        })
    except Exception as e:
        return json.dumps({
            "success": False, "symbol": None, "name": None, "price": None,
            "currency": "USD", "as_of": None, "error": str(e),
        })

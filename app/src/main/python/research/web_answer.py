"""General web lookups via DuckDuckGo's HTML endpoint (no API key)."""
import json

import requests
from bs4 import BeautifulSoup

_UA = ("Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 "
       "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36")


def answer_json(question):
    try:
        q = (question or "").strip()
        if not q:
            return json.dumps({"success": False, "results": [], "error": "empty question"})
        resp = requests.get(
            "https://html.duckduckgo.com/html/",
            params={"q": q},
            headers={"User-Agent": _UA},
            timeout=8,
        )
        resp.raise_for_status()
        soup = BeautifulSoup(resp.text, "html.parser")
        results = []
        for res in soup.select(".result"):
            a = res.select_one(".result__title a") or res.select_one("a.result__a")
            snippet = res.select_one(".result__snippet")
            if not a:
                continue
            results.append({
                "title": a.get_text(" ", strip=True),
                "snippet": snippet.get_text(" ", strip=True) if snippet else "",
                "url": a.get("href", ""),
            })
            if len(results) >= 3:
                break
        if not results:
            return json.dumps({"success": False, "results": [],
                               "error": "no results parsed"})
        return json.dumps({"success": True, "results": results, "error": None})
    except Exception as e:
        return json.dumps({"success": False, "results": [], "error": str(e)})

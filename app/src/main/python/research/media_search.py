"""Keyless media info via Wikipedia (accurate facts) + DuckDuckGo (reviews).

No API keys — every user gets rich movie/show/anime/game/book data out of the
box. Wikipedia's REST summary is comprehensive and correct across all media
types (unlike the sparse DuckDuckGo Instant-Answer fallback this replaces), and
a DDG HTML search adds current reception/review snippets for the LLM.
"""
import json
import re

import requests

# answer_json is reused for review snippets. Import works both on-device
# (Chaquopy package `research`) and in the host test (same directory).
try:
    from research.web_answer import answer_json
except ImportError:
    from web_answer import answer_json

_UA = {"User-Agent": "Mozilla/5.0 (Linux; Android 13) NEXUS/1.0"}
_WIKI_API = "https://en.wikipedia.org/w/api.php"
_WIKI_SUMMARY = "https://en.wikipedia.org/api/rest_v1/page/summary/"


def _wiki_lookup(query):
    """Search Wikipedia and return the top page's summary dict, or None."""
    try:
        r = requests.get(_WIKI_API, params={
            "action": "query", "list": "search", "srsearch": query,
            "format": "json", "srlimit": 1,
        }, headers=_UA, timeout=8)
        r.raise_for_status()
        hits = r.json().get("query", {}).get("search", [])
        if not hits:
            return None
        page = hits[0]["title"]
        s = requests.get(
            _WIKI_SUMMARY + requests.utils.quote(page.replace(" ", "_")),
            headers=_UA, timeout=8,
        )
        s.raise_for_status()
        d = s.json()
        extract = d.get("extract") or ""
        if not extract:
            return None
        return {
            "title": d.get("title") or page,
            "extract": extract,
            "description": d.get("description") or "",
            "thumbnail": (d.get("thumbnail") or {}).get("source"),
            "url": ((d.get("content_urls") or {}).get("desktop") or {}).get("page", ""),
        }
    except Exception:
        return None


def _year_from(*texts):
    for t in texts:
        m = re.search(r"\b(?:19|20)\d{2}\b", t or "")
        if m:
            return m.group(0)
    return ""


def resolve_media_json(title, media_type):
    """Keyless drop-in for aggregation.media_metadata.resolve_metadata_json.
    Same return shape so the watchlist path is unchanged."""
    wiki = _wiki_lookup("{} {}".format(title, (media_type or "").lower()).strip()) \
        or _wiki_lookup(title)
    if wiki:
        return json.dumps({
            "title": wiki["title"],
            "year": _year_from(wiki["description"], wiki["extract"]),
            "synopsis": wiki["extract"][:600],
            "genres": [],
            "posterUrl": wiki["thumbnail"],
            "externalId": "",
            "externalSource": "wikipedia",
            "used_fallback": False,
            "fallback_reason": None,
        })
    return json.dumps({
        "title": title, "year": "", "synopsis": "", "genres": [],
        "posterUrl": None, "externalId": "", "externalSource": "web",
        "used_fallback": True, "fallback_reason": "No web result found",
    })


def media_info_json(title, question):
    """Rich keyless context for the orchestrator's MEDIA_INFO synthesis:
    Wikipedia facts + a DuckDuckGo review/reception search."""
    wiki = _wiki_lookup(title) or {}
    try:
        web = json.loads(answer_json("{} {} review reception".format(title, question or "")))
    except Exception:
        web = {"results": []}
    ok = bool(wiki.get("extract")) or bool(web.get("results"))
    return json.dumps({
        "success": ok,
        "title": wiki.get("title") or title,
        "wikipedia_summary": wiki.get("extract", ""),
        "wikipedia_url": wiki.get("url", ""),
        "web_results": web.get("results", []),
        "error": None if ok else "no info found",
    })

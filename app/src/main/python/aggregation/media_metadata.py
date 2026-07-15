import json
import requests

# ─────────────────────────────────────────────────────────────────────────────
# AniList GraphQL — free, no key, for ANIME and MANGA
# ─────────────────────────────────────────────────────────────────────────────

_ANILIST_URL = "https://graphql.anilist.co"
_ANILIST_QUERY = """
query ($search: String, $type: MediaType) {
  Media(search: $search, type: $type) {
    title { romaji english }
    description(asHtml: false)
    coverImage { large }
    genres
    startDate { year }
    id
  }
}
"""

def _fetch_anilist(title, media_type):
    al_type = "ANIME" if media_type == "ANIME" else "MANGA"
    try:
        r = requests.post(
            _ANILIST_URL,
            json={"query": _ANILIST_QUERY, "variables": {"search": title, "type": al_type}},
            timeout=10
        )
        data = r.json().get("data", {}).get("Media")
        if not data:
            return None
        t = data.get("title", {})
        return {
            "title": t.get("english") or t.get("romaji") or title,
            "year": str(data.get("startDate", {}).get("year") or ""),
            "synopsis": (data.get("description") or "")[:500],
            "genres": data.get("genres", []),
            "posterUrl": (data.get("coverImage") or {}).get("large"),
            "externalId": str(data.get("id", "")),
            "externalSource": "anilist",
            "used_fallback": False,
            "fallback_reason": None
        }
    except Exception:
        return None


# ─────────────────────────────────────────────────────────────────────────────
# Google Books — free, no key, for BOOK
# ─────────────────────────────────────────────────────────────────────────────

def _fetch_google_books(title):
    try:
        r = requests.get(
            "https://www.googleapis.com/books/v1/volumes",
            params={"q": title, "maxResults": 1},
            timeout=10
        )
        items = r.json().get("items", [])
        if not items:
            return None
        vi = items[0].get("volumeInfo", {})
        thumb = vi.get("imageLinks", {}).get("thumbnail")
        if thumb:
            thumb = thumb.replace("http://", "https://")
        return {
            "title": vi.get("title", title),
            "year": str((vi.get("publishedDate") or "")[:4]),
            "synopsis": (vi.get("description") or "")[:500],
            "genres": vi.get("categories", []),
            "posterUrl": thumb,
            "externalId": items[0].get("id", ""),
            "externalSource": "google_books",
            "used_fallback": False,
            "fallback_reason": None
        }
    except Exception:
        return None


# ─────────────────────────────────────────────────────────────────────────────
# OMDb — optional key, for MOVIE / SHOW / DOCUMENTARY
# ─────────────────────────────────────────────────────────────────────────────

def _fetch_omdb(title, omdb_key):
    if not omdb_key:
        return None
    try:
        r = requests.get(
            "http://www.omdbapi.com/",
            params={"t": title, "apikey": omdb_key},
            timeout=10
        )
        d = r.json()
        if d.get("Response") != "True":
            return None
        poster = d.get("Poster") or ""
        return {
            "title": d.get("Title", title),
            "year": d.get("Year", ""),
            "synopsis": (d.get("Plot") or "")[:500],
            "genres": [g.strip() for g in (d.get("Genre") or "").split(",") if g.strip()],
            "posterUrl": poster if poster != "N/A" else None,
            "externalId": d.get("imdbID", ""),
            "externalSource": "omdb",
            "used_fallback": False,
            "fallback_reason": None
        }
    except Exception:
        return None


# ─────────────────────────────────────────────────────────────────────────────
# RAWG — optional key, for GAME
# ─────────────────────────────────────────────────────────────────────────────

def _fetch_rawg(title, rawg_key):
    if not rawg_key:
        return None
    try:
        r = requests.get(
            "https://api.rawg.io/api/games",
            params={"search": title, "key": rawg_key, "page_size": 1},
            timeout=10
        )
        results = r.json().get("results", [])
        if not results:
            return None
        g = results[0]
        return {
            "title": g.get("name", title),
            "year": str((g.get("released") or "")[:4]),
            "synopsis": "",
            "genres": [x.get("name", "") for x in g.get("genres", [])],
            "posterUrl": g.get("background_image"),
            "externalId": str(g.get("id", "")),
            "externalSource": "rawg",
            "used_fallback": False,
            "fallback_reason": None
        }
    except Exception:
        return None


# ─────────────────────────────────────────────────────────────────────────────
# DuckDuckGo Instant Answer — universal fallback, no key
# ─────────────────────────────────────────────────────────────────────────────

def _fetch_ddg(title, media_type):
    try:
        r = requests.get(
            "https://api.duckduckgo.com/",
            params={
                "q": "{} {}".format(title, media_type.lower()),
                "format": "json",
                "no_html": "1",
                "skip_disambig": "1",
                "no_redirect": "1"
            },
            timeout=10
        )
        d = r.json()
        abstract = d.get("Abstract") or d.get("AbstractText") or ""
        image = d.get("Image") or ""
        if image and not image.startswith("http"):
            image = "https://duckduckgo.com" + image
        return {
            "title": d.get("Heading") or title,
            "year": "",
            "synopsis": abstract[:500],
            "genres": [],
            "posterUrl": image if image else None,
            "externalId": "",
            "externalSource": "ddg",
            "used_fallback": True,
            "fallback_reason": None
        }
    except Exception:
        return {
            "title": title,
            "year": "",
            "synopsis": "",
            "genres": [],
            "posterUrl": None,
            "externalId": "",
            "externalSource": "ddg",
            "used_fallback": True,
            "fallback_reason": "Web search failed"
        }


# ─────────────────────────────────────────────────────────────────────────────
# HowLongToBeat — appended to GAME results
# ─────────────────────────────────────────────────────────────────────────────

def _fetch_hltb(title):
    try:
        from howlongtobeatpy import HowLongToBeat
        results = HowLongToBeat().search(title)
        if results:
            best = max(results, key=lambda r: r.similarity)
            hours = best.main_story
            return " Main story: ~{}h.".format(hours) if hours else ""
    except Exception:
        pass
    return ""


# ─────────────────────────────────────────────────────────────────────────────
# Public API
# ─────────────────────────────────────────────────────────────────────────────

_KNOWN_ANIME = [
    "naruto", "one piece", "bleach", "dragon ball", "attack on titan",
    "shingeki no kyojin", "demon slayer", "kimetsu no yaiba",
    "jujutsu kaisen", "jujutsu kaizen", "my hero academia", "boku no hero",
    "hunter x hunter", "fullmetal alchemist", "death note", "one punch man",
    "mob psycho", "chainsaw man", "spy x family", "tokyo ghoul",
    "sword art online", "cowboy bebop", "neon genesis evangelion",
    "steins gate", "code geass", "re:zero", "konosuba", "overlord",
    "black clover", "fairy tail", "gintama", "haikyuu", "kuroko",
    "slam dunk", "vinland saga", "berserk", "vagabond", "dorohedoro",
    "made in abyss", "frieren", "oshi no ko", "bocchi the rock",
    "dandadan", "sakamoto days", "solo leveling", "blue lock",
    "mashle", "undead unluck", "kaiju no 8", "wind breaker",
    "boruto", "dr. stone", "fire force", "promised neverland",
    "jojo", "jojo's bizarre", "dbz", "dbs", "aot", "snk", "mha",
    "bnha", "hxh", "fma", "fmab", "sao", "opm", "csm",
]

_KNOWN_MANHWA = [
    "tower of god", "solo leveling", "god of highschool",
    "noblesse", "omniscient reader", "the beginning after the end",
    "eleceed", "legend of the northern blade", "nano machine",
    "return of the mount hua sect", "trash of the count",
]


def detect_media_type(title):
    t = title.lower()
    if any(k in t for k in ["vol.", "volume", "chapter", "manga"]):
        return "MANGA"
    if any(k in t for k in ["manhwa", "webtoon"]):
        return "MANHWA"
    if any(k in t for k in _KNOWN_MANHWA):
        return "MANHWA"
    if any(k in t for k in [" anime", "anime "]):
        return "ANIME"
    if any(k in t for k in _KNOWN_ANIME):
        return "ANIME"
    if any(k in t for k in ["series", "season", "episode", " show", "tv show"]):
        return "SHOW"
    if any(k in t for k in ["documentary", "doc "]):
        return "DOCUMENTARY"
    if any(k in t for k in ["novel", " book", "biography", "autobiography"]):
        return "BOOK"
    if any(k in t for k in ["game", "minecraft", "fortnite", "pokemon", "zelda",
                              "mario", "rpg", "fps", "mmo", "playthrough"]):
        return "GAME"
    return "MOVIE"


def resolve_metadata(title, media_type, omdb_key="", rawg_key=""):
    result = None
    fallback_reason = None

    if media_type in ("ANIME", "MANGA", "MANHWA"):
        al_type = media_type if media_type != "MANHWA" else "MANGA"
        result = _fetch_anilist(title, al_type)
        if not result:
            fallback_reason = "AniList returned no results"

    elif media_type == "BOOK":
        result = _fetch_google_books(title)
        if not result:
            fallback_reason = "Google Books returned no results"

    elif media_type in ("MOVIE", "SHOW", "DOCUMENTARY"):
        if omdb_key:
            result = _fetch_omdb(title, omdb_key)
            if not result:
                fallback_reason = "OMDb returned no results"
        else:
            fallback_reason = "No OMDb API key provided"

    elif media_type == "GAME":
        if rawg_key:
            result = _fetch_rawg(title, rawg_key)
            if not result:
                fallback_reason = "RAWG returned no results"
        else:
            fallback_reason = "No RAWG API key provided"
        hltb = _fetch_hltb(title)
        if result and hltb:
            result["synopsis"] = (result.get("synopsis") or "") + hltb

    if not result:
        result = _fetch_ddg(title, media_type)
        result["used_fallback"] = True
        result["fallback_reason"] = fallback_reason or "Using web search fallback"

    if isinstance(result.get("genres"), list):
        result["genres"] = ",".join(result["genres"])

    return result


# ─── JSON bridge wrappers (called from Kotlin via callAttr) ──────────────────

def resolve_metadata_json(title, media_type, omdb_key, rawg_key):
    return json.dumps(resolve_metadata(title, media_type, omdb_key, rawg_key))


def detect_media_type_json(title):
    return json.dumps({"media_type": detect_media_type(title)})

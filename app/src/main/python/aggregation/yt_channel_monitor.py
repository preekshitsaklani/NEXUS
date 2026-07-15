import requests
import xml.etree.ElementTree as ET
import csv
import io
import re
import json

_HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (Linux; Android 15; Pixel 9) "
        "AppleWebKit/537.36 (KHTML, like Gecko) "
        "Chrome/131.0.0.0 Mobile Safari/537.36"
    )
}
_TIMEOUT = 20
_RSS_BASE = "https://www.youtube.com/feeds/videos.xml?channel_id={}"
_YT_NS = "http://www.youtube.com/xml/schemas/2015"
_ATOM_NS = "http://www.w3.org/2005/Atom"


def resolve_channel_id(channel_url: str) -> dict:
    url = channel_url.strip()

    # Already a raw channel ID
    if re.match(r'^UC[\w-]{22}$', url):
        return {"success": True, "channel_id": url, "channel_name": url, "error": None}

    if not url.startswith("http"):
        url = "https://" + url

    try:
        resp = requests.get(url, headers=_HEADERS, timeout=_TIMEOUT)
        resp.raise_for_status()
        html = resp.text

        # Try canonical link
        m = re.search(r'<link rel="canonical" href="[^"]*?/channel/(UC[\w-]{22})"', html)
        if not m:
            m = re.search(r'<meta property="og:url" content="[^"]*?/channel/(UC[\w-]{22})"', html)
        if not m:
            m = re.search(r'"channelId":\s*"(UC[\w-]{22})"', html)

        if not m:
            return {
                "success": False, "channel_id": None, "channel_name": None,
                "error": "Could not resolve channel ID. Try pasting the full channel URL."
            }

        channel_id = m.group(1)
        name_m = re.search(r'<meta property="og:title" content="([^"]+)"', html)
        channel_name = name_m.group(1) if name_m else channel_id

        return {"success": True, "channel_id": channel_id, "channel_name": channel_name, "error": None}

    except requests.exceptions.ConnectionError:
        return {"success": False, "channel_id": None, "channel_name": None,
                "error": "No internet connection."}
    except Exception as e:
        return {"success": False, "channel_id": None, "channel_name": None, "error": str(e)}


def fetch_new_videos(channel_id: str, last_seen_video_id: str = None) -> list:
    try:
        rss_url = _RSS_BASE.format(channel_id)
        resp = requests.get(rss_url, headers=_HEADERS, timeout=_TIMEOUT)
        resp.raise_for_status()

        root = ET.fromstring(resp.text)
        new_videos = []

        for entry in root.findall(f"{{{_ATOM_NS}}}entry"):
            video_id_el = entry.find(f"{{{_YT_NS}}}videoId")
            title_el    = entry.find(f"{{{_ATOM_NS}}}title")
            link_el     = entry.find(f"{{{_ATOM_NS}}}link")
            published_el = entry.find(f"{{{_ATOM_NS}}}published")

            if video_id_el is None:
                continue

            vid_id = video_id_el.text
            if vid_id == last_seen_video_id:
                break  # Rest already processed

            title     = title_el.text if title_el is not None else ""
            url       = link_el.get("href", "") if link_el is not None else f"https://youtu.be/{vid_id}"
            published = published_el.text if published_el is not None else ""
            is_short  = "/shorts/" in url

            new_videos.append({
                "video_id": vid_id,
                "title":    title,
                "url":      url,
                "published": published,
                "is_short": is_short,
            })

        return new_videos

    except Exception:
        return []


def parse_takeout_csv(csv_text: str) -> list:
    results = []
    try:
        reader = csv.DictReader(io.StringIO(csv_text))
        for row in reader:
            cid   = row.get("Channel Id", "").strip()
            curl  = row.get("Channel Url", "").strip()
            cname = row.get("Channel Title", "").strip()
            if cid and cname:
                results.append({
                    "channel_id":   cid,
                    "channel_name": cname,
                    "channel_url":  curl or f"https://www.youtube.com/channel/{cid}",
                })
    except Exception:
        pass
    return results


# JSON bridge wrappers for Kotlin via Chaquopy

def resolve_channel_id_json(channel_url: str) -> str:
    return json.dumps(resolve_channel_id(channel_url))


def fetch_new_videos_json(channel_id: str, last_seen_video_id: str = "") -> str:
    return json.dumps(fetch_new_videos(channel_id, last_seen_video_id or None))


def parse_takeout_csv_json(csv_text: str) -> str:
    return json.dumps(parse_takeout_csv(csv_text))

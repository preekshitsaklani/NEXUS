import re
from urllib.parse import urlparse


class URLType:
    YOUTUBE_VIDEO = "youtube_video"
    YOUTUBE_SHORT = "youtube_short"
    VIDEO_OTHER = "video_other"
    WEBSITE = "website"
    UNKNOWN = "unknown"

VIDEO_PLATFORM_PATTERNS = {
    URLType.YOUTUBE_VIDEO: [
        r'(youtube\.com/watch\?v=)',
        r'(youtu\.be/)',
        r'(youtube\.com/embed/)',
    ],
    URLType.YOUTUBE_SHORT: [
        r'(youtube\.com/shorts/)',
    ],
    URLType.VIDEO_OTHER: [
        r'(vimeo\.com/\d+)',
        r'(dailymotion\.com/video/)',
        r'(twitch\.tv/videos/)',
        r'(bitchute\.com/video/)',
        r'(odysee\.com/@)',
        r'(rumble\.com/)',
    ],
}


def classify_url(url: str) -> dict:
    url = url.strip()

    if not url.startswith(('http://', 'https://')):
        url = 'https://' + url

    parsed = urlparse(url)
    domain = parsed.netloc.lower().replace('www.', '')

    if 'youtube.com' in domain or 'youtu.be' in domain:
        if '/shorts/' in url:
            return {
                "url": url,
                "type": URLType.YOUTUBE_SHORT,
                "platform": "YouTube Shorts",
                "supported": True,
                "video_id": _extract_yt_id(url)
            }
        else:
            return {
                "url": url,
                "type": URLType.YOUTUBE_VIDEO,
                "platform": "YouTube",
                "supported": True,
                "video_id": _extract_yt_id(url)
            }

    for url_type, patterns in VIDEO_PLATFORM_PATTERNS.items():
        if url_type in (URLType.YOUTUBE_VIDEO, URLType.YOUTUBE_SHORT):
            continue
        for pattern in patterns:
            if re.search(pattern, url):
                return {
                    "url": url,
                    "type": url_type,
                    "platform": _get_platform_name(domain),
                    "supported": False,
                    "video_id": None
                }

    return {
        "url": url,
        "type": URLType.WEBSITE,
        "platform": domain,
        "supported": True,
        "video_id": None
    }


def classify_multiple(urls_text: str) -> list:
    urls = [
        line.strip()
        for line in urls_text.strip().split('\n')
        if line.strip()
    ]
    return [classify_url(url) for url in urls]


def _extract_yt_id(url: str) -> str:
    patterns = [
        r'youtu\.be/([a-zA-Z0-9_-]{11})',
        r'[?&]v=([a-zA-Z0-9_-]{11})',
        r'youtube\.com/embed/([a-zA-Z0-9_-]{11})',
        r'youtube\.com/shorts/([a-zA-Z0-9_-]{11})',
    ]
    for pattern in patterns:
        match = re.search(pattern, url)
        if match:
            return match.group(1)
    return None


def _get_platform_name(domain: str) -> str:
    names = {
        'vimeo.com': 'Vimeo',
        'dailymotion.com': 'Dailymotion',
        'twitch.tv': 'Twitch',
        'bitchute.com': 'BitChute',
        'odysee.com': 'Odysee',
        'rumble.com': 'Rumble',
    }
    for key, name in names.items():
        if key in domain:
            return name
    return domain
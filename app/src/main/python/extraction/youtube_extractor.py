import re
import time
import requests
from youtube_transcript_api import YouTubeTranscriptApi
from youtube_transcript_api._errors import (
    TranscriptsDisabled,
    NoTranscriptFound,
    VideoUnavailable,
    RequestBlocked,
    IpBlocked,
)

_HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (Linux; Android 15; Pixel 9) "
        "AppleWebKit/537.36 (KHTML, like Gecko) "
        "Chrome/131.0.0.0 Mobile Safari/537.36"
    ),
    "Accept-Language": "en-US,en;q=0.9",
    "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
    "Referer": "https://www.youtube.com/",
}


def _make_session() -> requests.Session:
    s = requests.Session()
    s.headers.update(_HEADERS)
    return s


def extract_video_id(url: str) -> str:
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

    if re.match(r'^[a-zA-Z0-9_-]{11}$', url.strip()):
        return url.strip()

    raise ValueError(f"Cannot extract video ID from: {url}")


def extract_transcript(video_url: str) -> dict:
    try:
        video_id = extract_video_id(video_url)
    except ValueError as e:
        return {
            "success": False,
            "title": "",
            "text": "",
            "segments": [],
            "error": str(e)
        }

    last_error = None
    for attempt in range(3):
        if attempt > 0:
            time.sleep(2 ** attempt)  # 2s, 4s
        result = _try_extract(video_id)
        if result["success"] or not result.get("_retryable"):
            result.pop("_retryable", None)
            return result
        last_error = result

    last_error.pop("_retryable", None)
    last_error["error"] = (
        "YouTube is temporarily blocking requests. "
        "Please wait a minute and try again."
    )
    return last_error


def _try_extract(video_id: str) -> dict:
    try:
        api = YouTubeTranscriptApi(http_client=_make_session())
        transcript_list = api.list(video_id)

        transcript = None

        try:
            transcript = transcript_list.find_manually_created_transcript(['en'])
        except Exception:
            pass

        if transcript is None:
            try:
                transcript = transcript_list.find_generated_transcript(['en'])
            except Exception:
                pass

        if transcript is None:
            try:
                for t in transcript_list:
                    transcript = t.translate('en')
                    break
            except Exception:
                pass

        if transcript is None:
            return {
                "success": False,
                "title": video_id,
                "text": "",
                "segments": [],
                "error": "No transcript available in any language"
            }

        fetched = transcript.fetch()

        full_text = " ".join(
            s.text.strip()
            for s in fetched
            if s.text.strip()
        )

        return {
            "success": True,
            "title": video_id,
            "text": full_text,
            "segments": [
                {"text": s.text, "start": s.start, "duration": s.duration}
                for s in fetched
            ],
            "error": None
        }

    except TranscriptsDisabled:
        return {
            "success": False,
            "title": video_id,
            "text": "",
            "segments": [],
            "error": "Transcripts are disabled for this video"
        }
    except NoTranscriptFound:
        return {
            "success": False,
            "title": video_id,
            "text": "",
            "segments": [],
            "error": "No transcript found for this video"
        }
    except VideoUnavailable:
        return {
            "success": False,
            "title": video_id,
            "text": "",
            "segments": [],
            "error": "Video is unavailable (private, deleted, or age-restricted)"
        }
    except (RequestBlocked, IpBlocked):
        return {
            "success": False,
            "title": video_id,
            "text": "",
            "segments": [],
            "error": "blocked",
            "_retryable": True,
        }
    except Exception as e:
        return {
            "success": False,
            "title": video_id,
            "text": "",
            "segments": [],
            "error": f"Unexpected error: {str(e)}"
        }
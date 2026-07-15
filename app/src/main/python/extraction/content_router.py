from extraction.url_classifier import classify_url, classify_multiple, URLType
from extraction.youtube_extractor import extract_transcript
from extraction.web_extractor import extract_web_content
import json

def extract(url: str) -> dict:
    classification = classify_url(url)

    if classification["type"] in (URLType.YOUTUBE_VIDEO, URLType.YOUTUBE_SHORT):
        result = extract_transcript(url)
        return {
            "success": result["success"],
            "title": result["title"],
            "text": result["text"],
            "source_type": "youtube",
            "error": result["error"]
        }

    elif classification["type"] == URLType.VIDEO_OTHER:
        return {
            "success": False,
            "title": "",
            "text": "",
            "source_type": "video_unsupported",
            "error": (
                f"{classification['platform']} videos are not yet supported. "
                f"Currently supported: YouTube. "
                f"Support for other platforms coming soon."
            )
        }

    elif classification["type"] == URLType.WEBSITE:
        result = extract_web_content(url)
        return {
            "success": result["success"],
            "title": result["title"],
            "text": result["text"],
            "source_type": "website",
            "error": result["error"]
        }

    else:
        return {
            "success": False,
            "title": "",
            "text": "",
            "source_type": "unknown",
            "error": f"Cannot determine content type for: {url}"
        }


def extract_multiple(urls_text: str) -> list:
    classifications = classify_multiple(urls_text)
    results = []

    for classification in classifications:
        result = extract(classification["url"])
        result["url"] = classification["url"]
        result["platform"] = classification["platform"]
        results.append(result)

    return results

def extract_as_json(url: str) -> str:
    result = extract(url)
    return json.dumps(result)


def extract_multiple_as_json(urls_text: str) -> str:
    results = extract_multiple(urls_text)
    return json.dumps(results)
import re
import requests
from bs4 import BeautifulSoup


def extract_web_content(url: str) -> dict:
    try:
        headers = {
            'User-Agent': (
                'Mozilla/5.0 (Linux; Android 15) '
                'AppleWebKit/537.36 (KHTML, like Gecko) '
                'Chrome/120.0.0.0 Mobile Safari/537.36'
            )
        }

        response = requests.get(url, headers=headers, timeout=30)
        response.raise_for_status()

        html = response.text
        soup = BeautifulSoup(html, 'html.parser')

        title = _extract_title(soup)

        for tag in soup.find_all(['script', 'style', 'nav', 'footer',
                                   'header', 'aside', 'iframe']):
            tag.decompose()

        noise_classes = [
            'sidebar', 'advertisement', 'ad-', 'social',
            'share', 'comment', 'footer', 'nav', 'menu',
            'cookie', 'popup', 'modal', 'banner'
        ]
        for cls in noise_classes:
            for el in soup.find_all(
                attrs={"class": lambda c: c and cls in str(c).lower()}
            ):
                el.decompose()

        main_content = soup.find('article') or soup.find('main')
        if main_content:
            text = main_content.get_text(separator='\n', strip=True)
        else:
            text = soup.get_text(separator='\n', strip=True)

        lines = text.split('\n')
        cleaned_lines = [
            line.strip() for line in lines
            if len(line.strip()) > 20
        ]
        text = '\n'.join(cleaned_lines)

        text = re.sub(r'\n{3,}', '\n\n', text)

        if len(text) < 100:
            return {
                "success": False,
                "title": title or url,
                "text": text,
                "error": "Could not extract enough text from this page"
            }

        return {
            "success": True,
            "title": title or url,
            "text": text,
            "error": None
        }

    except requests.Timeout:
        return {
            "success": False,
            "title": url,
            "text": "",
            "error": "Request timed out after 30 seconds"
        }
    except requests.RequestException as e:
        return {
            "success": False,
            "title": url,
            "text": "",
            "error": f"Failed to fetch page: {str(e)}"
        }
    except Exception as e:
        return {
            "success": False,
            "title": url,
            "text": "",
            "error": f"Unexpected error: {str(e)}"
        }


def _extract_title(soup: BeautifulSoup) -> str:
    og = soup.find('meta', property='og:title')
    if og and og.get('content'):
        return og['content']

    if soup.title and soup.title.string:
        return soup.title.string.strip()

    h1 = soup.find('h1')
    if h1:
        return h1.get_text(strip=True)

    return None
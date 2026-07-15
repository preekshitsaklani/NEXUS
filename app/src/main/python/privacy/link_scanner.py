import json
import urllib.request
import urllib.parse
import urllib.error
import ssl
import socket
import re

POPULAR_DOMAINS = [
    "google.com", "facebook.com", "amazon.com", "microsoft.com",
    "apple.com", "paypal.com", "netflix.com", "twitter.com",
    "instagram.com", "youtube.com", "linkedin.com", "github.com",
    "dropbox.com", "whatsapp.com", "telegram.org", "reddit.com",
    "stackoverflow.com", "wikipedia.org", "yahoo.com", "bing.com",
    "outlook.com", "gmail.com", "icloud.com", "spotify.com",
    "airbnb.com", "booking.com", "uber.com", "zomato.com",
    "paytm.com", "flipkart.com", "myntra.com", "snapdeal.com",
    "sbi.co.in", "hdfcbank.com", "icicibank.com", "axisbank.com",
    "hdfc.com", "kotak.com", "yesbank.com", "phonepe.com",
]

URL_SHORTENERS = {
    "bit.ly", "t.co", "tinyurl.com", "goo.gl", "ow.ly", "is.gd",
    "buff.ly", "short.link", "tiny.cc", "rb.gy", "cutt.ly",
    "shorturl.at", "v.gd", "snipurl.com", "su.pr", "qr.ae",
    "dlvr.it", "soo.gd", "shorte.st", "adf.ly",
}

SUSPICIOUS_TLDS = {
    ".xyz", ".tk", ".ml", ".ga", ".cf", ".gq", ".pw", ".top",
    ".loan", ".work", ".click", ".party", ".racing", ".review",
    ".science", ".win", ".bid", ".download", ".stream", ".zip",
    ".mov", ".country", ".kim", ".cricket", ".faith",
}

PHISHING_KEYWORDS = {
    "login", "signin", "sign-in", "verify", "verification", "update",
    "confirm", "secure", "account", "password", "credential", "banking",
    "wallet", "suspended", "locked", "unusual-activity", "urgent",
    "alert", "recover", "reset-password", "validate", "authenticate",
    "refund", "prize", "winner", "claim", "limited-offer", "free-gift",
}

IP_PATTERN = re.compile(r'^(\d{1,3}\.){3}\d{1,3}$')
UNICODE_LOOKALIKES = set('\u0430\u0435\u043e\u0440\u0441\u0443\u0445\u0456\u0446\u04cf')


def _edit_distance(s1, s2):
    m, n = len(s1), len(s2)
    if m < n:
        s1, s2, m, n = s2, s1, n, m
    dp = list(range(n + 1))
    for i in range(1, m + 1):
        prev = dp[0]
        dp[0] = i
        for j in range(1, n + 1):
            temp = dp[j]
            dp[j] = prev if s1[i - 1] == s2[j - 1] else 1 + min(prev, dp[j], dp[j - 1])
            prev = temp
    return dp[n]


def _root_domain(hostname):
    hostname = hostname.lower()
    if hostname.startswith("www."):
        hostname = hostname[4:]
    parts = hostname.split(".")
    return ".".join(parts[-2:]) if len(parts) >= 2 else hostname


def _check_typosquatting(hostname):
    root = _root_domain(hostname)
    for popular in POPULAR_DOMAINS:
        if root == popular:
            return None
        popular_base = popular.split(".")[0]
        host_base = root.split(".")[0]
        if len(host_base) >= 4 and len(popular_base) >= 4:
            if 1 <= _edit_distance(host_base, popular_base) <= 2:
                return f"'{root}' closely resembles '{popular}' — possible typosquatting"
    return None


def _has_homograph(hostname):
    if any(c in UNICODE_LOOKALIKES for c in hostname):
        return True
    try:
        encoded = hostname.encode('idna').decode('ascii')
        return 'xn--' in encoded
    except Exception:
        return False


class _NoRedirectHandler(urllib.request.HTTPRedirectHandler):
    def http_error_301(self, req, fp, code, msg, headers):
        raise urllib.error.HTTPError(req.full_url, code, msg, headers, fp)
    http_error_302 = http_error_301
    http_error_303 = http_error_301
    http_error_307 = http_error_301
    http_error_308 = http_error_301


def scan_url(url_string):
    result = {
        "original_url": url_string,
        "final_url": url_string,
        "redirect_chain": [],
        "risk_level": "safe",
        "risk_score": 0,
        "flags": [],
        "ssl_valid": False,
        "redirect_count": 0,
        "is_url_shortener": False,
        "typosquatting_warning": None,
        "homograph_warning": False,
        "ip_in_url": False,
        "suspicious_port": False,
        "suspicious_tld": False,
        "http_only": False,
        "phishing_keywords": [],
        "domain_changed": False,
        "error": None,
    }

    try:
        url = url_string.strip()
        if not url.startswith(("http://", "https://")):
            url = "https://" + url
        result["original_url"] = url

        parsed = urllib.parse.urlparse(url)
        hostname = (parsed.hostname or "").lower()
        original_root = _root_domain(hostname)

        if hostname and IP_PATTERN.match(hostname):
            result["ip_in_url"] = True
            result["flags"].append("IP address used as hostname — legitimate sites use domain names")
            result["risk_score"] += 25

        if parsed.scheme == "http":
            result["http_only"] = True
            result["flags"].append("Unencrypted connection (HTTP) — all data sent in plaintext")
            result["risk_score"] += 15

        if parsed.port and parsed.port not in (80, 443, 8080, 8443):
            result["suspicious_port"] = True
            result["flags"].append(f"Unusual port {parsed.port} — legitimate sites rarely use non-standard ports")
            result["risk_score"] += 20

        for tld in SUSPICIOUS_TLDS:
            if hostname.endswith(tld):
                result["suspicious_tld"] = True
                result["flags"].append(f"High-risk domain extension '{tld}' — commonly abused for phishing")
                result["risk_score"] += 20
                break

        for shortener in URL_SHORTENERS:
            if shortener in hostname:
                result["is_url_shortener"] = True
                result["flags"].append(f"URL shortener ({shortener}) hides the real destination")
                result["risk_score"] += 10
                break

        typo = _check_typosquatting(hostname)
        if typo:
            result["typosquatting_warning"] = typo
            result["flags"].append(typo)
            result["risk_score"] += 35

        if hostname and _has_homograph(hostname):
            result["homograph_warning"] = True
            result["flags"].append("Unicode lookalike characters detected in domain — visual deception attack")
            result["risk_score"] += 40

        url_lower = url.lower()
        found_kw = [kw for kw in PHISHING_KEYWORDS if kw in url_lower]
        if found_kw:
            result["phishing_keywords"] = found_kw
            result["flags"].append(f"Phishing keywords in URL: {', '.join(found_kw[:5])}")
            result["risk_score"] += min(30, 10 * len(found_kw))

        # Follow redirect chain
        chain = []
        current = url
        opener = urllib.request.build_opener(_NoRedirectHandler())

        for _ in range(10):
            chain.append(current)
            try:
                req = urllib.request.Request(
                    current,
                    headers={"User-Agent": "Mozilla/5.0 (compatible; NEXUS-Scanner/1.0)"},
                    method="HEAD"
                )
                opener.open(req, timeout=6)
                break
            except urllib.error.HTTPError as e:
                loc = e.headers.get("Location")
                if loc:
                    current = urllib.parse.urljoin(current, loc)
                else:
                    break
            except Exception:
                break

        result["redirect_chain"] = chain
        result["redirect_count"] = len(chain) - 1
        result["final_url"] = current

        final_parsed = urllib.parse.urlparse(current)
        final_host = (final_parsed.hostname or "").lower()
        final_root = _root_domain(final_host)

        if final_root and original_root and final_root != original_root:
            result["domain_changed"] = True
            result["flags"].append(
                f"Redirects to a completely different domain: {original_root} → {final_root}"
            )
            result["risk_score"] += 25

        if result["redirect_count"] > 3:
            result["flags"].append(
                f"Excessive redirect chain ({result['redirect_count']} hops) — common obfuscation tactic"
            )
            result["risk_score"] += 15

        # SSL verification on final destination
        if final_parsed.scheme == "https" and final_host:
            try:
                ctx = ssl.create_default_context()
                with socket.create_connection((final_host, 443), timeout=5) as raw:
                    with ctx.wrap_socket(raw, server_hostname=final_host):
                        pass
                result["ssl_valid"] = True
            except ssl.SSLCertVerificationError:
                result["flags"].append("SSL certificate is invalid or issued by an untrusted authority")
                result["risk_score"] += 30
            except Exception:
                pass
        elif final_parsed.scheme == "http":
            result["flags"].append("Final destination uses unencrypted HTTP")
            result["risk_score"] += 10

    except Exception as e:
        result["error"] = str(e)
        result["flags"].append(f"Scanner error: {e}")

    score = min(100, result["risk_score"])
    result["risk_score"] = score
    result["risk_level"] = (
        "dangerous" if score >= 55
        else "suspicious" if score >= 20
        else "safe"
    )
    return json.dumps(result)

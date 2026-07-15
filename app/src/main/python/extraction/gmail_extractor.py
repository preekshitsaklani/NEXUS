import imaplib
import email
from email.header import decode_header
import json
import hashlib
import re


def _decode_header_value(value):
    if value is None:
        return ""
    parts = []
    for fragment, charset in decode_header(value):
        if isinstance(fragment, bytes):
            try:
                parts.append(fragment.decode(charset or "utf-8", errors="replace"))
            except Exception:
                parts.append(fragment.decode("latin-1", errors="replace"))
        else:
            parts.append(fragment)
    return "".join(parts)


def _strip_html(html):
    html = re.sub(r"<(script|style)[^>]*>.*?</(script|style)>", "", html,
                  flags=re.DOTALL | re.IGNORECASE)
    html = re.sub(r"<(br|p|div|h[1-6]|li|tr)[^>]*>", "\n", html, flags=re.IGNORECASE)
    html = re.sub(r"<[^>]+>", "", html)
    for src, dst in [("&amp;", "&"), ("&lt;", "<"), ("&gt;", ">"),
                     ("&nbsp;", " "), ("&#39;", "'"), ("&quot;", '"')]:
        html = html.replace(src, dst)
    lines = [line.strip() for line in html.splitlines() if line.strip()]
    return "\n".join(lines)


def _extract_text(msg):
    plain = ""
    html_fallback = ""

    if msg.is_multipart():
        for part in msg.walk():
            ct = part.get_content_type()
            if "attachment" in str(part.get("Content-Disposition", "")):
                continue
            if ct == "text/plain" and not plain:
                try:
                    charset = part.get_content_charset() or "utf-8"
                    plain = part.get_payload(decode=True).decode(charset, errors="replace")
                except Exception:
                    pass
            elif ct == "text/html" and not html_fallback:
                try:
                    charset = part.get_content_charset() or "utf-8"
                    raw = part.get_payload(decode=True).decode(charset, errors="replace")
                    html_fallback = _strip_html(raw)
                except Exception:
                    pass
    else:
        try:
            charset = msg.get_content_charset() or "utf-8"
            payload = msg.get_payload(decode=True).decode(charset, errors="replace")
            if msg.get_content_type() == "text/plain":
                plain = payload
            else:
                html_fallback = _strip_html(payload)
        except Exception:
            pass

    return (plain or html_fallback).strip()


def _is_newsletter(msg):
    return bool(
        msg.get("List-Unsubscribe")
        or msg.get("List-ID")
        or msg.get("Precedence", "").lower() in ("bulk", "list")
        or "newsletter" in msg.get("Subject", "").lower()
    )


def _make_uid(sender, subject, date):
    raw = f"{sender}|{subject}|{date}"
    return "email://" + hashlib.sha256(raw.encode()).hexdigest()[:24]


def fetch_newsletters(imap_host, imap_port, email_address, password,
                      label="INBOX", max_items=20):
    results = []
    mail = None
    try:
        mail = imaplib.IMAP4_SSL(imap_host, int(imap_port))
        mail.login(email_address, password)
        mail.select(label)

        _, data = mail.search(None, "UNSEEN")
        ids = data[0].split() if data[0] else []

        for msg_id in reversed(ids[-int(max_items):]):
            try:
                _, msg_data = mail.fetch(msg_id, "(RFC822)")
                msg = email.message_from_bytes(msg_data[0][1])

                if not _is_newsletter(msg):
                    continue

                subject = _decode_header_value(msg.get("Subject", "No Subject"))
                sender  = _decode_header_value(msg.get("From", ""))
                date    = msg.get("Date", "")
                body    = _extract_text(msg)

                if len(body) < 150:
                    continue

                results.append({
                    "success": True,
                    "uid": _make_uid(sender, subject, date),
                    "title": subject,
                    "sender": sender,
                    "date": date,
                    "text": body[:10000],
                    "source_type": "email",
                    "error": None,
                })
            except Exception as e:
                results.append({
                    "success": False, "uid": "", "title": "", "sender": "",
                    "date": "", "text": "", "source_type": "email", "error": str(e),
                })
    except Exception as e:
        results.append({
            "success": False, "uid": "", "title": "", "sender": "",
            "date": "", "text": "", "source_type": "email", "error": str(e),
        })
    finally:
        if mail:
            try:
                mail.logout()
            except Exception:
                pass

    return results


def fetch_newsletters_as_json(imap_host, imap_port, email_address, password,
                               label="INBOX", max_items=20):
    return json.dumps(
        fetch_newsletters(imap_host, imap_port, email_address, password, label, int(max_items))
    )

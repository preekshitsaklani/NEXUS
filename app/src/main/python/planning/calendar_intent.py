import json
import re
from datetime import datetime, timedelta


def build_calendar_prompt_json(user_text: str) -> str:
    """Build the LLM prompt for calendar intent extraction."""
    now = datetime.now()
    today_str = now.strftime("%A, %B %d %Y, %H:%M")
    prompt = (
        f"Extract calendar event or reminder details from this user request.\n"
        f"Today is {today_str}.\n\n"
        f'User request: "{user_text}"\n\n'
        "Output ONLY valid JSON with this exact structure:\n"
        '{"intent":"event","title":"...","date_description":"tomorrow",'
        '"time":"14:00","duration_minutes":60,"is_all_day":false,"notes":""}\n\n'
        "intent must be: event, reminder, query, or none\n"
        'For queries output: {"intent":"query","filter":"today"} '
        '(filter is today, week, or all)\n'
        'If not calendar-related output: {"intent":"none"}\n\n'
        "JSON:"
    )
    return json.dumps({"prompt": prompt, "today_iso": now.isoformat()})


def parse_datetime_json(intent_json: str, today_iso: str) -> str:
    """Enrich LLM intent JSON with absolute start_ms and end_ms timestamps."""
    try:
        intent = json.loads(_extract_json(intent_json))
        if intent.get("intent") not in ("event", "reminder"):
            return json.dumps(intent)

        today = datetime.fromisoformat(today_iso)
        date_desc = intent.get("date_description", "").lower()
        time_str = intent.get("time")
        duration = int(intent.get("duration_minutes", 60))
        is_all_day = bool(intent.get("is_all_day", False))

        target_date = _resolve_date(date_desc, today)

        hour, minute = 9, 0
        if time_str:
            try:
                parts = str(time_str).split(":")
                hour = int(parts[0])
                minute = int(parts[1]) if len(parts) > 1 else 0
            except (ValueError, IndexError):
                pass

        if is_all_day:
            start_dt = target_date.replace(hour=0, minute=0, second=0, microsecond=0)
            end_dt = start_dt + timedelta(days=1)
        else:
            start_dt = target_date.replace(hour=hour, minute=minute,
                                           second=0, microsecond=0)
            end_dt = start_dt + timedelta(minutes=duration)

        result = dict(intent)
        result["start_ms"] = int(start_dt.timestamp() * 1000)
        result["end_ms"] = int(end_dt.timestamp() * 1000)
        return json.dumps(result)
    except Exception as e:
        return json.dumps({"intent": "none", "error": str(e)})


def _extract_json(text: str) -> str:
    """Pull the first {...} block out of a string (handles LLM prose wrapper)."""
    start = text.find("{")
    end = text.rfind("}")
    if start >= 0 and end > start:
        return text[start:end + 1]
    return '{"intent":"none"}'


def _resolve_date(desc: str, today: datetime) -> datetime:
    """Map a natural-language date description to a concrete date."""
    if not desc or "today" in desc:
        return today
    if "tomorrow" in desc:
        return today + timedelta(days=1)
    if "yesterday" in desc:
        return today - timedelta(days=1)

    # "next <weekday>" or just "<weekday>"
    day_map = {
        "monday": 0, "tuesday": 1, "wednesday": 2, "thursday": 3,
        "friday": 4, "saturday": 5, "sunday": 6
    }
    for name, num in day_map.items():
        if name in desc:
            ahead = (num - today.weekday()) % 7
            if ahead == 0 and "next" in desc:
                ahead = 7
            elif ahead == 0:
                ahead = 7  # default to next occurrence
            return today + timedelta(days=ahead)

    # "in N days/hours"
    m = re.search(r"in\s+(\d+)\s+(day|days)", desc)
    if m:
        return today + timedelta(days=int(m.group(1)))

    # month name + day number e.g. "march 25" or "25 march"
    month_map = {
        "january": 1, "february": 2, "march": 3, "april": 4,
        "may": 5, "june": 6, "july": 7, "august": 8,
        "september": 9, "october": 10, "november": 11, "december": 12
    }
    for mname, mnum in month_map.items():
        if mname in desc:
            day_match = re.search(r"\b(\d{1,2})\b", desc)
            if day_match:
                day = int(day_match.group(1))
                year = today.year
                try:
                    candidate = today.replace(month=mnum, day=day,
                                              hour=0, minute=0, second=0)
                    if candidate.date() < today.date():
                        candidate = candidate.replace(year=year + 1)
                    return candidate
                except ValueError:
                    pass

    return today  # fallback

import json

_QUESTION_WORDS = {
    "what", "when", "why", "who", "how", "is", "are",
    "does", "did", "can", "has", "will", "should", "tell"
}


def parse_order_ask(query):
    """
    Splits '/order-ask' query into (title, question).
    Scans tokens left-to-right; stops at first question word.
    Everything before = title. From that word onward = question.
    If no question word found: title = full query, question = "Tell me about this."
    """
    tokens = query.strip().split()
    for i, token in enumerate(tokens):
        if token.lower() in _QUESTION_WORDS:
            title = " ".join(tokens[:i]).strip()
            question = " ".join(tokens[i:]).strip()
            if title:
                return title, question
    return query.strip(), "Tell me about this."


def build_media_context(title, media_type, question, stored_metadata_json):
    """
    Builds an LLM prompt for answering a question about a media item.
    Uses locally stored metadata only — no network call at Q&A time.
    """
    meta = {}
    if stored_metadata_json:
        try:
            meta = json.loads(stored_metadata_json)
        except Exception:
            pass

    year = meta.get("year") or ""
    synopsis = meta.get("synopsis") or "No synopsis available."
    genres = meta.get("genres") or ""

    year_str = " ({})".format(year) if year else ""
    genres_str = "\nGenres: {}".format(genres) if genres else ""
    type_str = media_type.lower().replace("_", " ")

    return (
        "You are a knowledgeable assistant. Answer the following question about "
        "{}{}, a {}.\n"
        "Synopsis: {}{}\n"
        "Use your training knowledge to supplement the above context.\n"
        "Question: {}\n"
        "Answer:"
    ).format(title, year_str, type_str, synopsis, genres_str, question)


# ─── JSON bridge wrappers ─────────────────────────────────────────────────────

def parse_order_ask_json(query):
    title, question = parse_order_ask(query)
    return json.dumps({"title": title, "question": question})


def build_media_context_json(title, media_type, question, stored_metadata_json):
    return build_media_context(title, media_type, question, stored_metadata_json)

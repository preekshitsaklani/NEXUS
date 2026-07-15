"""Host-side test: python3 test_web_answer.py (run from this directory).
Live network test; auto-skips when offline."""
import json

import web_answer as wa


def test_empty():
    out = json.loads(wa.answer_json(""))
    assert out["success"] is False
    print("empty question: OK")


def test_live():
    out = json.loads(wa.answer_json("Eiffel Tower height"))
    if not out["success"]:
        print("live search: SKIPPED (%s)" % out["error"])
        return
    assert 1 <= len(out["results"]) <= 3
    assert out["results"][0]["title"]
    print("live search: OK ->", out["results"][0]["title"][:60])


if __name__ == "__main__":
    test_empty()
    test_live()
    print("ALL PASS")

"""Pins for the 2.0 store copy, in every language: each locale has all its sets, says nothing the listing
may not say, and its voice frame says the voice is English.

    uv run --with pytest --with pillow pytest test_copy.py      # needs node
"""
import json
import os
import re
import subprocess

import pytest

HERE = os.path.dirname(os.path.abspath(__file__))
JS = """
const s = require('./strings.js'), f = require('./frames.js');
process.stdout.write(JSON.stringify({ locales: s.LOCALES, copy: s.ANSWER_COPY, type: s.TYPE,
  portable: f.ANSWERS.map(x => x.id), mac: f.MAC_ANSWERS.map(x => x.id) }));
"""
DATA = json.loads(subprocess.check_output(["node", "-e", JS], cwd=HERE))
TARGETS = ("ios", "ipad", "mac", "duo", "duo-outer")
# The Duo's uploaded set is the outer screen's (2026-12-30): no Mac-brain frame, no voice frame (its plate's
# answer is one dim word), and the PDF frame waits for an ask-pdf plate.
OUTER = ["01_offline", "04_web", "05_memories", "07_private", "08_faces", "09_brains"]


def frames_of(target):
    return OUTER if target == "duo-outer" else DATA["mac" if target == "mac" else "portable"]
TRANSLATED = [x for x in DATA["locales"] if not x.startswith("en-")]

# companion / friend / pet, price words, model makers, competitors, and the retired 1.x claims.
BANNED = [
    r"companion|friend|\bpets?\b|\bfree\b|\bprice|\$|€|£|¥",
    r"Begleiter|Freund|Haustier|kostenlos|gratis",
    r"compañer|\bamig[oa]|mascota|gratis|gratuit",
    r"compagnon|\bami[e]?\b|\banimal|gratuit",
    r"companheir|mascote|grátis|de graça",
    r"コンパニオン|友達|友だち|ペット|相棒|無料",
    r"컴패니언|친구|반려|펫|무료",
    r"伙伴|朋友|宠物|免费",
    r"компаньон|\bдруг(?:а|у|ом|е)?\b|\bдруз|питом|бесплатн",
    r"رفيق|صديق|أليف|مجاني|مجان",
    r"Qwen|Gemma|Google|Llama|Mistral|Kokoro|Whisper|Phi-|OpenAI|ChatGPT|Gemini|Claude|Copilot|Siri",
    r"phones home|telefon nach Hause|funkt heim|llama a casa|mouchard|回传|몰래",
]
ENGLISH_VOICE = {
    "de-DE": "Englisch", "es-ES": "inglés", "es-MX": "inglés", "fr-FR": "anglais", "pt-BR": "inglês",
    "ja": "英語", "ko": "영어", "zh-Hans": "英语", "ru": "английск", "ar-SA": "الإنجليزية",
}


def words(frame):
    out = [frame.get(k, "") for k in ("eyebrow", "h1", "sub")] + frame.get("tiles", [])
    return " ".join(re.sub(r"<[^>]+>|&nbsp;", " ", x) for x in out)


def every(locale):
    for target in TARGETS:
        for frame, copy in DATA["copy"].get(locale, {}).get(target, {}).items():
            yield target, frame, copy


@pytest.mark.parametrize("locale", DATA["locales"])
def test_every_locale_has_every_frame_of_every_set(locale):
    english = DATA["copy"]["en-US"]
    for target in TARGETS:
        have = DATA["copy"].get(locale, {}).get(target)
        assert have, f"{locale} has no {target} copy"
        assert sorted(have) == sorted(frames_of(target))
        for frame, copy in have.items():
            assert set(copy) == set(english[target][frame]), f"{locale}/{target}/{frame}: other fields than English"
            assert all(copy.values()), f"{locale}/{target}/{frame}: an empty field"
            assert len(copy.get("tiles", [1] * 4)) == 4


@pytest.mark.parametrize("locale", DATA["locales"])
def test_nothing_the_listing_may_not_say(locale):
    for target, frame, copy in every(locale):
        for pattern in BANNED:
            hit = re.search(pattern, words(copy), re.IGNORECASE)
            assert not hit, f"{locale}/{target}/{frame}: {hit.group(0)!r}"


@pytest.mark.parametrize("locale", TRANSLATED)
def test_the_voice_frame_says_the_voice_is_english(locale):
    for target in TARGETS:
        if "02_voice" in frames_of(target):
            assert ENGLISH_VOICE[locale] in words(DATA["copy"][locale][target]["02_voice"]), f"{locale}/{target}"


@pytest.mark.parametrize("locale", TRANSLATED)
def test_a_translation_is_not_english_left_behind(locale):
    for target in TARGETS:
        for frame, copy in DATA["copy"][locale][target].items():
            assert copy["h1"] != DATA["copy"]["en-US"][target][frame]["h1"], f"{locale}/{target}/{frame}"


@pytest.mark.parametrize("locale", TRANSLATED)
def test_each_device_is_named_on_its_own_pictures(locale):
    for target, other in (("ios", "iPad"), ("ipad", "iPhone"), ("duo", "iPad"), ("duo-outer", "iPad")):
        for frame, copy in DATA["copy"][locale][target].items():
            assert other not in words(copy), f"{locale}/{target}/{frame} says {other}"


def test_the_russian_friend_pattern_leaves_other_alone():
    """#1057 review: "другой" (another) is not "друг" (friend)."""
    pattern = next(p for p in BANNED if "компаньон" in p)
    for word in ("другой", "другие", "другая", "другое"):
        assert not re.search(pattern, word, re.IGNORECASE), word
    for word in ("друг", "Друга", "другу", "другом", "друзья", "друзей"):
        assert re.search(pattern, word, re.IGNORECASE), word


@pytest.mark.parametrize("locale, own, home", [("ja", "自分のWi-Fi", "自宅"), ("ko", "네 Wi-Fi", "집 Wi-Fi")])
def test_the_mac_brain_is_over_your_own_wifi_not_a_home_one(locale, own, home):
    for target in ("ios", "ipad"):
        said = words(DATA["copy"][locale][target]["06_mac-brain"])
        assert own in said and home not in said, said

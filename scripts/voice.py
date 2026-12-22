#!/usr/bin/env python3
"""Records Zenith's voice: every sentence part the apps can say, into sounds/voice/*.ogg.

    ./gradlew -q :core:phrases > phrases.tsv
    python3 scripts/voice.py phrases.tsv [part/parts]        # 1/4 … 4/4 side by side

Only what is missing is made: delete a file to have it said again. The voice is Supertonic 3's "F3"
(named Claire in the app); its licence, OpenRAIL-M, claims no right over what it says. Each recording
is listened to by a speech recogniser and said again, with another seed, until it is understood word
for word: a voice that mumbles a number would be worse than none. A large recogniser gives a second
opinion when the small one, quick but hard of hearing, does not understand. What neither ever
understands is printed.

Needs: pip install supertonic faster-whisper ; apt install ffmpeg.
"""
import re
import subprocess
import sys
import unicodedata
from difflib import SequenceMatcher
from pathlib import Path

import numpy as np

OUT = Path(__file__).resolve().parent.parent / "sounds" / "voice"
VOICE, STEPS, SPEED, RATE = "F3", 12, 1.05, 44_100
TRIES = 8

ONES = ("zéro un deux trois quatre cinq six sept huit neuf dix onze douze treize quatorze quinze seize dix-sept dix-huit "
        "dix-neuf").split()
TENS = {2: "vingt", 3: "trente", 4: "quarante", 5: "cinquante", 6: "soixante", 8: "quatre-vingt"}

# Said with the voice up, something follows ("Radar fixe dans 300 mètres, limité à 80").
GOES_ON = re.compile(r"^(Radar|Début|Fin|Voiture|Itinéraire|ta moyenne).*(\d|mètres|kilomètres?|en cours|tronçon)$")
ENDS = re.compile(r"^Radar (feu rouge|passage à niveau) dans")


# The voice says the x of "dix", "six" and "soixante" as it is written ("cent diks"): spelt as they sound.
X = [
    (r"\bdix-sept\b", "disse-sept"), (r"\bdix-huit\b", "dizuit"), (r"\bdix-neuf\b", "diz-neuf"), (r"\bsoixante", "soissante"),
    (r"\b([ds]i)x(?= (?:cent|kilomètre|mètre|point|minute|seconde))", r"\1"), (r"\b([ds]i)x\b", r"\1ss"),
]


def words(n: int) -> str:
    """A number in words: the voice cannot read figures."""
    if n < 20:
        return ONES[n]
    if n < 100:
        ten, one = divmod(n, 10)
        if ten in (7, 9):
            ten, one = ten - 1, one + 10
        if one == 0:
            return TENS[ten] + ("s" if ten == 8 else "")
        return TENS[ten] + (" et " if one in (1, 11) and ten != 8 else "-") + ONES[one]
    hundreds, rest = divmod(n, 100)
    if hundreds >= 10:
        return "mille" + (" " + words(n - 1000) if n > 1000 else "")
    head = "cent" if hundreds == 1 else ONES[hundreds] + (" cent" if rest else " cents")
    return head + (" " + words(rest) if rest else "")


def said(phrase: str) -> str:
    text = re.sub(r"(\d+),(\d)", lambda m: f"{words(int(m[1]))} virgule {words(int(m[2]))}", phrase)
    text = re.sub(r"\d+", lambda m: words(int(m[0])), text)
    for written, sounds in X:
        text = re.sub(written, sounds, text)
    if text.endswith((".", ",")):
        return text
    return text + ("," if GOES_ON.match(phrase) and not ENDS.match(phrase) else ".")


def plain(text: str) -> str:
    text = text.lower().replace("km/h", "").replace("’", "'")
    text = re.sub(r"\bkm\b", "kilometres", re.sub(r"\bm\b", "metres", text))
    text = re.sub(r"\bvirgule\b", ",", text)
    text = re.sub(r"(\d)\s*,\s*(\d)", r"\1.\2", text)
    text = re.sub(r"\bun (?=point|kilom)", "1 ", text)
    text = "".join(c for c in unicodedata.normalize("NFD", text) if not unicodedata.combining(c))
    # The recogniser writes a number either way.
    text = LETTERS.sub(lambda m: DIGITS[re.sub("[- ]+", " ", m[0])], text)
    return " ".join(re.sub(r"[^a-z0-9.']+", " ", text.replace(". ", " ")).strip(" .").split())


DIGITS = {words(n).replace("é", "e").replace("-", " "): str(n) for n in range(200) if n != 1}
LETTERS = re.compile(r"\b(?:" + "|".join(w.replace(" ", "[- ]+") for w in sorted(DIGITS, key=len, reverse=True)) + r")\b")


def understood(phrase: str, heard: str) -> float:
    """0 when a number is wrong, else how close the words are (1: the same)."""
    want, got = plain(phrase), plain(heard)
    numbers = re.compile(r"\d+(?:\.\d+)?")
    if numbers.findall(want) != numbers.findall(got):
        return 0.0
    return SequenceMatcher(None, want.replace(" ", ""), got.replace(" ", "")).ratio()


def clean(x: np.ndarray) -> np.ndarray:
    """Cut to the voice, at an even loudness, ending in silence."""
    level = np.convolve(np.abs(x), np.ones(441) / 441, "same")
    on = np.where(level > 0.04 * level.max())[0]
    x = x[max(0, on[0] - 900): on[-1] + 3_500].copy()
    power = np.convolve(x**2, np.ones(4_410) / 4_410, "same")
    x *= 0.19 / np.sqrt(power[power > power.max() * 0.05].mean())
    # Peaks rounded rather than cut: a loud voice that never crackles.
    over = np.abs(x) > 0.7
    x[over] = np.sign(x[over]) * (0.7 + 0.25 * np.tanh((np.abs(x[over]) - 0.7) / 0.25))
    fade = min(1_500, len(x) // 4)
    x[-fade:] *= np.linspace(1, 0, fade)
    return x


def encode(x: np.ndarray, out: Path) -> None:
    """Opus at 16 kbit/s, made for voices: half the size of AAC for the same clarity."""
    raw = (np.clip(x, -1, 1) * 32_767).astype("<i2").tobytes()
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "s16le", "-ar", str(RATE), "-ac", "1", "-i", "-", "-ar", "48000",
                    "-c:a", "libopus", "-b:a", "16k", "-application", "voip", "-frame_duration", "20", "-map_metadata", "-1",
                    "-fflags", "+bitexact", "-flags:a", "+bitexact", str(out)], input=raw, check=True)


def main() -> None:
    from faster_whisper import WhisperModel
    from supertonic import TTS

    part, parts = (int(n) for n in (sys.argv[2] if len(sys.argv) > 2 else "1/1").split("/"))
    todo = [line.rstrip("\n").split("\t") for line in open(sys.argv[1], encoding="utf-8")][part - 1:: parts]
    todo = [(clip, phrase) for clip, phrase in todo if not (OUT / f"{clip}.ogg").exists()]
    OUT.mkdir(parents=True, exist_ok=True)
    tts = TTS(auto_download=True, intra_op_num_threads=1)
    style = tts.get_voice_style(voice_name=VOICE)
    judges = {}

    def heard_by(name: str, sound: np.ndarray) -> str:
        if name not in judges:
            judges[name] = WhisperModel(name, device="cpu", compute_type="int8", cpu_threads=1)
        return " ".join(s.text for s in judges[name].transcribe(sound, language="fr", beam_size=3)[0]).strip()

    for clip, phrase in todo:
        best = (0.0, None, "")
        for seed in range(TRIES):
            np.random.seed(seed)
            audio, _ = tts.synthesize(said(phrase), voice_style=style, total_steps=STEPS, speed=SPEED, lang="fr")
            x = clean(np.asarray(audio, dtype=np.float32).reshape(-1))
            # 16 kHz for the recogniser, between two silences as it likes.
            at = np.arange(0, len(x), RATE / 16_000)
            low = np.concatenate([np.zeros(8_000), np.interp(at, np.arange(len(x)), x), np.zeros(8_000)]).astype(np.float32)
            for judge in ("small", "large-v3-turbo"):
                heard = heard_by(judge, low)
                score = understood(phrase, heard)
                if score > best[0] or best[1] is None:
                    best = (score, x, heard)
                if score >= 0.9:
                    break
            if best[0] >= 0.9:
                break
        encode(best[1], OUT / f"{clip}.ogg")
        if best[0] < 0.9:
            print(f"{best[0]:.2f}\t{clip}\t{phrase}\t{best[2]}", flush=True)


if __name__ == "__main__":
    main()

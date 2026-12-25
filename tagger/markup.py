"""The labelled-sentence format of the noun tagger's data, and the checks every line must pass.

A line is one colloquial Burmese sentence with three kinds of marks placed straight in the text:

    [ကား]      N  a common noun used as a noun: LeeBoard may swap it
    {လက်}ခံ    X  a noun-shaped piece of a fixed expression: not about the thing, so not swapped
    <ရန်ကုန်>   P  a name, a religious word, a people or language, an address term: never swapped

Everything else is unmarked. See labelling.md for the rules.
"""

from __future__ import annotations

OPEN = {"[": "N", "{": "X", "<": "P"}
CLOSE = {"]": "N", "}": "X", ">": "P"}
BRACKET = {"N": "[]", "X": "{}", "P": "<>"}

ASAT, VIRAMA, DOT_BELOW = "\u103a", "\u1039", "\u1037"
ALLOWED_OTHER = set(" ?!.,…-'\"()") | set("၊။")


class BadLine(ValueError):
    pass


def normalize(text: str) -> str:
    """The same two reorderings as SwapEngine.normalize."""
    return text.replace("\u102f\u102d", "\u102d\u102f").replace("\u103a\u1037", "\u1037\u103a")


def is_syllable_start(text: str, index: int) -> bool:
    """A port of SwapEngine.isSyllableStart."""
    if index <= 0 or index >= len(text):
        return True
    c = text[index]
    if "\u102b" <= c <= "\u103e":
        return False
    if not ("\u1000" <= c <= "\u1021"):
        return True
    if text[index - 1] == VIRAMA:
        return False
    nxt = text[index + 1] if index + 1 < len(text) else ""
    if nxt in (ASAT, VIRAMA):
        return False
    if nxt == DOT_BELOW and index + 2 < len(text) and text[index + 2] == ASAT:
        return False
    return True


def syllables(text: str) -> list[tuple[int, int]]:
    """(start, end) of every syllable; a run of anything that is not Burmese is cut per character."""
    starts = [i for i in range(len(text)) if is_syllable_start(text, i)]
    return list(zip(starts, starts[1:] + [len(text)]))


def parse(line: str) -> tuple[str, list[tuple[int, int, str]]]:
    """Returns the plain text and its (start, end, kind) spans. Raises BadLine on malformed marks."""
    text: list[str] = []
    spans: list[tuple[int, int, str]] = []
    opened: tuple[int, str] | None = None
    for ch in line.strip():
        if ch in OPEN:
            if opened is not None:
                raise BadLine("nested mark")
            opened = (len(text), OPEN[ch])
        elif ch in CLOSE:
            if opened is None or opened[1] != CLOSE[ch]:
                raise BadLine("unmatched mark")
            if opened[0] == len(text):
                raise BadLine("empty mark")
            spans.append((opened[0], len(text), opened[1]))
            opened = None
        else:
            text.append(ch)
    if opened is not None:
        raise BadLine("unclosed mark")
    return "".join(text), spans


def render(text: str, spans: list[tuple[int, int, str]]) -> str:
    out, at = [], 0
    for start, end, kind in sorted(spans):
        out += [text[at:start], BRACKET[kind][0], text[start:end], BRACKET[kind][1]]
        at = end
    return "".join(out) + text[at:]


def check(line: str) -> tuple[str, list[tuple[int, int, str]]]:
    """parse(), plus everything a usable line has to satisfy. Raises BadLine with the reason."""
    text, spans = parse(line)
    if not text.strip():
        raise BadLine("empty")
    if normalize(text) != text:
        raise BadLine("marks out of storage order")
    burmese = 0
    for i, c in enumerate(text):
        if "\u1000" <= c <= "\u104f":
            burmese += 1
            # ေ and ြ are stored after their consonant. Before it means Zawgyi.
            if c in "\u1031\u103c" and (i == 0 or not ("\u1000" <= text[i - 1] <= "\u1021" or "\u103b" <= text[i - 1] <= "\u103e")):
                raise BadLine("Zawgyi ordering")
        elif "\u1050" <= c <= "\u109f":
            raise BadLine("Zawgyi or non-Burmese Myanmar-block character")
        elif not (c in ALLOWED_OTHER or (c.isascii() and c.isalnum())):
            raise BadLine(f"unexpected character {c!r}")
    if burmese < 2:
        raise BadLine("not Burmese")
    if "၏" in text or "၌" in text or text.rstrip("။ ").endswith("သည်"):
        raise BadLine("literary style")
    fixed = []
    for start, end, kind in spans:
        # A possessive's creaky tone belongs to the noun's last syllable: [အမေ]့ is [အမေ့].
        if end < len(text) and text[end] == DOT_BELOW:
            end += 1
        piece = text[start:end]
        if not all("\u1000" <= c <= "\u103f" for c in piece):
            raise BadLine("mark holds something other than Burmese letters")
        if not (is_syllable_start(text, start) and is_syllable_start(text, end)):
            raise BadLine("mark cuts a syllable")
        fixed.append((start, end, kind))
    return text, fixed

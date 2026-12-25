"""Trains the noun tagger and compares it with the word-list rule on its own.

    python tagger/train.py            train, then report on the test sets
    python tagger/train.py --write    also write the model the app ships and the engine's parity test data

The tagger labels every syllable O, N, X or P (see markup.py) with an averaged perceptron and
Viterbi decoding. Weights are whole numbers, so NounTagger.kt reaches exactly the same answers.

A stretch of N syllables is only swapped if it starts with a noun the tagger knows: one of the
noun list, or one it met at least twice as a noun in training. That keeps it off names and other
words it has never seen, which look like nouns from where they stand in a sentence.
"""

from __future__ import annotations

import argparse
import json
import random
from collections import defaultdict
from pathlib import Path

import markup

HERE = Path(__file__).parent
ROOT = HERE.parent
NOUNS = ROOT / "app" / "src" / "main" / "assets" / "nouns.json"
MODEL = ROOT / "app" / "src" / "main" / "assets" / "tagger.txt"
PARITY = ROOT / "engine" / "src" / "test" / "resources" / "tagger-parity.txt"

LABELS = ["O", "N", "X", "P"]
SCALE = 1000
NEVER = -100_000_000

# A feature whose largest weight is below this (in thousandths) is dropped: it was barely used
# in training, and without it the model is a third of the size and scores the same.
PRUNE = 1500

# A noun outside the list must be seen this often as a noun in training to count as known.
KNOWN_AFTER = 2


def syllables(text: str) -> list[str]:
    return [text[start:end] for start, end in markup.syllables(text)]


def load(path: Path) -> list[tuple[list[str], list[str]]]:
    """Each line as its syllables and their labels."""
    out = []
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        text, spans = markup.check(line)
        labels = [next((kind for a, b, kind in spans if a <= start < b), "O") for start, _ in markup.syllables(text)]
        out.append((syllables(text), labels))
    return out


class Lexicon:
    """The noun list, matched the way SwapEngine matches it: longest noun first, on whole syllables."""

    def __init__(self, nouns: list[str]):
        self.nouns = sorted({markup.normalize(n) for n in nouns})
        self._set = set(self.nouns)
        self.longest = max(len(markup.syllables(n)) for n in self.nouns)

    def match(self, syls: list[str]) -> list[str]:
        """B where a listed noun starts, I inside one, O elsewhere."""
        tags = ["O"] * len(syls)
        i = 0
        while i < len(syls):
            for n in range(min(self.longest, len(syls) - i), 0, -1):
                if "".join(syls[i:i + n]) in self._set:
                    tags[i:i + n] = ["B"] + ["I"] * (n - 1)
                    i += n
                    break
            else:
                i += 1
        return tags


def features(syls: list[str], lex: list[str], i: int) -> list[str]:
    def at(k: int) -> str:
        return syls[k] if 0 <= k < len(syls) else "^" if k < 0 else "$"

    def lat(k: int) -> str:
        return lex[k] if 0 <= k < len(lex) else "-"

    w0, p1, p2, n1, n2 = at(i), at(i - 1), at(i - 2), at(i + 1), at(i + 2)
    return [
        "b", f"w0={w0}", f"p1={p1}", f"p2={p2}", f"n1={n1}", f"n2={n2}",
        f"p1w0={p1}|{w0}", f"w0n1={w0}|{n1}", f"p2p1={p2}|{p1}", f"n1n2={n1}|{n2}",
        f"p1w0n1={p1}|{w0}|{n1}", f"w0n1n2={w0}|{n1}|{n2}",
        f"l0={lat(i)}", f"l0n={lat(i)}|{lat(i + 1)}", f"lp0={lat(i - 1)}|{lat(i)}", f"l0w0={lat(i)}|{w0}", f"l0n1={lat(i)}|{n1}",
    ]


def is_letters(syl: str) -> bool:
    """Only Burmese letters can carry a label. Digits, Latin, spaces and punctuation are always O."""
    return "\u1000" <= syl[0] <= "\u103f"


class Tagger:
    def __init__(self, lexicon: Lexicon, learned: list[str] = ()):
        self.lexicon = lexicon
        # Nouns outside the list that training showed to be nouns. See learn_nouns().
        self.learned = sorted(learned)
        self.known = set(lexicon.nouns) | set(self.learned)
        self.w: dict[str, list] = defaultdict(lambda: [0.0] * len(LABELS))
        self.trans: list[list] = [[0.0] * len(LABELS) for _ in LABELS]

    def prepare(self, syls: list[str]) -> tuple[list[list[str]], list[bool]]:
        lex = self.lexicon.match(syls)
        return [features(syls, lex, i) for i in range(len(syls))], [is_letters(s) for s in syls]

    def decode(self, feats: list[list[str]], letters: list[bool]) -> list[int]:
        n, k = len(feats), len(LABELS)
        if n == 0:
            return []
        emit = []
        for fs, open_ in zip(feats, letters):
            if not open_:
                emit.append([0] + [NEVER] * (k - 1))
                continue
            row = [0] * k
            for f in fs:
                ws = self.w.get(f)
                if ws:
                    for y in range(k):
                        row[y] += ws[y]
            emit.append(row)
        score, back = emit[0][:], []
        for i in range(1, n):
            new, ptr = [0] * k, [0] * k
            for y in range(k):
                best = 0
                for p in range(1, k):
                    if score[p] + self.trans[p][y] > score[best] + self.trans[best][y]:
                        best = p
                new[y], ptr[y] = score[best] + self.trans[best][y] + emit[i][y], best
            score = new
            back.append(ptr)
        y = 0
        for p in range(1, k):
            if score[p] > score[y]:
                y = p
        path = [y]
        for ptr in reversed(back):
            y = ptr[y]
            path.append(y)
        return path[::-1]

    def predict(self, syls: list[str]) -> list[str]:
        return [LABELS[y] for y in self.decode(*self.prepare(syls))]

    def train(self, data: list[tuple[list[str], list[str]]], epochs: int, seed: int = 0) -> None:
        # Averaging: running totals, and the step at which each weight was last brought up to date.
        tot: dict[str, list[float]] = defaultdict(lambda: [0.0] * len(LABELS))
        at: dict[str, list[int]] = defaultdict(lambda: [0] * len(LABELS))
        ttot = [[0.0] * len(LABELS) for _ in LABELS]
        tat = [[0] * len(LABELS) for _ in LABELS]
        step = 0

        def bump(f: str, y: int, by: float) -> None:
            tot[f][y] += (step - at[f][y]) * self.w[f][y]
            at[f][y] = step
            self.w[f][y] += by

        def bump_trans(p: int, y: int, by: float) -> None:
            ttot[p][y] += (step - tat[p][y]) * self.trans[p][y]
            tat[p][y] = step
            self.trans[p][y] += by

        rng = random.Random(seed)
        prepared = [(*self.prepare(syls), [LABELS.index(l) for l in labels]) for syls, labels in data]
        for _ in range(epochs):
            rng.shuffle(prepared)
            for feats, letters, gold in prepared:
                step += 1
                guess = self.decode(feats, letters)
                if guess == gold:
                    continue
                for i, fs in enumerate(feats):
                    if guess[i] != gold[i]:
                        for f in fs:
                            bump(f, gold[i], 1.0)
                            bump(f, guess[i], -1.0)
                    if i and (guess[i - 1], guess[i]) != (gold[i - 1], gold[i]):
                        bump_trans(gold[i - 1], gold[i], 1.0)
                        bump_trans(guess[i - 1], guess[i], -1.0)

        # Every weight becomes its average over all steps, as a whole number of thousandths.
        averaged = {}
        for f, ws in self.w.items():
            for y in range(len(LABELS)):
                bump(f, y, 0.0)
            row = [round(tot[f][y] / step * SCALE) for y in range(len(LABELS))]
            if max(abs(x) for x in row) >= PRUNE:
                averaged[f] = row
        for p in range(len(LABELS)):
            for y in range(len(LABELS)):
                bump_trans(p, y, 0.0)
                self.trans[p][y] = round(ttot[p][y] / step * SCALE)
        self.w = averaged

    def swaps(self, syls: list[str]) -> list[tuple[int, int]]:
        """What the keyboard swaps: for each stretch of N that starts with a known noun, the
        longest known noun at its start, as (first syllable, one past the last)."""
        out = []
        for start, end in sorted(runs(self.predict(syls))):
            for stop in range(end, start, -1):
                if "".join(syls[start:stop]) in self.known:
                    out.append((start, stop))
                    break
        return out

    def save(self, path: Path) -> None:
        """Line 1: the labels. Line 2: the noun list. Line 3: the nouns learned in training. Then
        one line of transitions per label, then one line per feature: the feature, a tab, and its
        weight for each label."""
        lines = [" ".join(LABELS), " ".join(self.lexicon.nouns), " ".join(self.learned)]
        lines += [" ".join(map(str, row)) for row in self.trans]
        lines += [f"{f}\t{' '.join(map(str, ws))}" for f, ws in sorted(self.w.items())]
        path.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")

    @classmethod
    def read(cls, path: Path) -> "Tagger":
        lines = path.read_text(encoding="utf-8").split("\n")
        assert lines[0].split(" ") == LABELS
        tagger = cls(Lexicon(lines[1].split(" ")), [n for n in lines[2].split(" ") if n])
        tagger.trans = [[int(x) for x in lines[3 + i].split(" ")] for i in range(len(LABELS))]
        tagger.w = {}
        for line in lines[3 + len(LABELS):]:
            if line:
                f, ws = line.rsplit("\t", 1)
                tagger.w[f] = [int(x) for x in ws.split(" ")]
        return tagger


def runs(labels: list[str]) -> set[tuple[int, int]]:
    """(start, end) of every stretch of N: nouns written joined count as one."""
    out, start = set(), None
    for i, l in enumerate(labels + ["O"]):
        if l == "N" and start is None:
            start = i
        elif l != "N" and start is not None:
            out.add((start, i))
            start = None
    return out


def learn_nouns(data: list[tuple[list[str], list[str]]], lexicon: Lexicon) -> list[str]:
    """Nouns that training marks at least KNOWN_AFTER times and that no known noun already
    starts: ထမင်းဆိုင် adds nothing while ထမင်း is known, so it still comes out as လီးဆိုင်."""
    seen: dict[str, int] = defaultdict(int)
    for syls, labels in data:
        for start, end in runs(labels):
            seen["".join(syls[start:end])] += 1
    known = set(lexicon.nouns)
    learned = []
    for noun in sorted((n for n, count in seen.items() if count >= KNOWN_AFTER), key=lambda n: (len(n), n)):
        syls = syllables(noun)
        if not any("".join(syls[:k]) in known for k in range(1, len(syls) + 1)):
            known.add(noun)
            learned.append(noun)
    return learned


def score(data: list[tuple[list[str], list[str]]], swaps) -> dict[str, float]:
    """How [swaps] does against the labels. A swap is right if it starts where a labelled noun
    starts and stays inside it: the keyboard swaps the first noun of a compound and keeps the rest."""
    nouns = found = made = right = spoiled = protected = 0
    for syls, gold in data:
        labelled = runs(gold)
        mine = swaps(syls)
        good = [s for s in mine if any(s[0] == g[0] and s[1] <= g[1] for g in labelled)]
        nouns += len(labelled)
        found += sum(1 for g in labelled if any(s[0] == g[0] for s in good))
        made += len(mine)
        right += len(good)
        spoiled += len(good) < len(mine)
        protected += sum(1 for s in mine if "P" in gold[s[0]:s[1]])
    return {
        "nouns found": found / max(nouns, 1),
        "swaps that are right": right / max(made, 1),
        "messages with a wrong swap": spoiled / len(data),
        "messages with a name or the like swapped": protected / len(data),
    }


def main() -> None:
    args = argparse.ArgumentParser()
    args.add_argument("--epochs", type=int, default=10)
    args.add_argument("--write", action="store_true", help="write the app's model and the engine's parity test data")
    opts = args.parse_args()

    lexicon = Lexicon(json.loads(NOUNS.read_text(encoding="utf-8"))["nouns"])
    train = load(HERE / "data" / "train.txt")
    tagger = Tagger(lexicon, learn_nouns(train, lexicon))
    tagger.train(train, opts.epochs)

    def by_list(syls: list[str]) -> list[tuple[int, int]]:
        """The noun list on its own, as SwapEngine uses it: the first noun of each run."""
        tags = lexicon.match(syls)
        out = []
        for i, tag in enumerate(tags):
            if tag == "B" and (i == 0 or tags[i - 1] == "O"):
                stop = i + 1
                while stop < len(tags) and tags[stop] == "I":
                    stop += 1
                out.append((i, stop))
        return out

    systems = {"word list alone": by_list, "tagger": tagger.swaps}
    evals = {}
    for name in ["eval-natural", "eval-hard", "eval-human"]:
        evals[name] = load(HERE / "data" / f"{name}.txt")
        print(f"\n{name}: {len(evals[name])} messages")
        results = {system: score(evals[name], swaps) for system, swaps in systems.items()}
        for metric in next(iter(results.values())):
            print(f"  {metric:52s}" + "".join(f"  {system}: {r[metric]:6.1%}" for system, r in results.items()))

    if opts.write:
        tagger.save(MODEL)
        shipped = Tagger.read(MODEL)
        # What the shipped file answers for some messages. NounTagger.kt must answer the same.
        sample = [syls for data in evals.values() for syls, _ in data[::5]]
        PARITY.parent.mkdir(parents=True, exist_ok=True)
        with PARITY.open("w", encoding="utf-8", newline="\n") as out:
            for syls in sample:
                starts = [0]
                for s in syls:
                    starts.append(starts[-1] + len(s))
                spans = ",".join(f"{starts[a]}-{starts[b]}" for a, b in shipped.swaps(syls))
                out.write(f"{''.join(syls)}\t{''.join(shipped.predict(syls))}\t{spans}\n")
        print(f"\nwrote {MODEL.relative_to(ROOT)}: {MODEL.stat().st_size / 1e6:.2f} MB, {len(tagger.w)} features, {len(tagger.learned)} learned nouns")
        print(f"wrote {PARITY.relative_to(ROOT)}: {len(sample)} messages")


if __name__ == "__main__":
    main()

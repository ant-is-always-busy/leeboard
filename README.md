# Leeဘုတ် (LeeBoard)

**ကီးဘုတ် မဟုတ်တဲ့ Leeဘုတ်**

LeeBoard is a Burmese keyboard for Android with one feature. It listens carefully to what you
type, considers it, and sends something worse.

It is a parody of the current wave of Burmese keyboard apps. It is also a working keyboard.

## Features

- **Smart swaps.** Polite words and everyday phrases are replaced with hand-written profanity.
- **One noun.** When a sentence is hit, every common noun in it becomes လီး, so
  `ကားမောင်းနေတယ်` is sent as `လီးမောင်းနေတယ်`. A small model reads the words around each one, so
  လက် goes in `လက်နာတယ်` and stays in `လက်ခံတယ်`.
- **Next-word suggestions.** Greetings and well-wishes are left intact, and a suitable insult is
  offered to follow them.
- **King mode.** Users who swear unaided are recognised, scolded and left uncorrected.
- **Three spellings.** လီး, ယီး or lee. Tap the second chip in the toolbar to choose how the word
  is written, for audiences of differing delicacy.
- **Three intensity levels.** Rude, Ruder and လီးဘုတ် mode. Tap the chip in the toolbar to change it.
- **Pause.** One toolbar button, for when you are talking to your boss.
- **Undo.** Backspace straight after a swap restores what you typed.
- **Some respect.** A sentence that mentions ဘုရား, ဘုန်းကြီး, တရား or ဗလီ is left exactly as typed.
- **1 keyboard included.** Standard Burmese Unicode layout.
- **2 themes.** Light and dark. They follow your system setting.
- **Calculator:** not added.
- **Privacy.** LeeBoard requests no permissions. It has no internet access, so nothing you type
  can leave your phone. Your data is safe. Your reputation is not.

## Status

Version 0.1.0. The unit tests, lint and a release build all pass. The release build has been
tested on emulators only: Android 17 on a phone-sized screen and on a small one (320 × 640),
Android 14, and Android 8, the oldest version it runs on. Each was tried upright and on its
side, and Android 14 and 17 in both themes.

Measured on the Android 17 emulator with the release build:

| What | Result |
| --- | --- |
| Reading the dictionary and the model when the keyboard starts | 100 to 230 ms, off the main thread; keys type meanwhile |
| Handling one key, in an ordinary text field | 1.5 ms (median), 5.5 ms (99th percentile) |
| Handling one key, in a Chrome text field | 11 ms (median), 24 ms (99th percentile); nearly all of it is Chrome answering |
| Drawing a frame while typing | 17 ms (median), the same as scrolling Settings on that emulator |
| Opening the app from cold | 0.9 s |

Two things have not happened yet. It has not been tried on a physical phone. And no person has
checked the sentences the noun tagger learns from: a language model wrote and labelled them. See
"How well the tagger does" below for what that costs.

## Build, test, release

Open the folder in Android Studio and let it sync, or from a terminal:

```
./gradlew :engine:test :app:testDebugUnitTest   # every unit test, no device needed
./gradlew :app:lintRelease                      # lint: any warning fails the build
./gradlew :app:installDebug                     # build and install on a connected device
./gradlew :app:assembleRelease                  # the release build, shrunk with R8
python tagger/train.py --write                  # retrain the noun tagger (Python 3.10+, no packages)
```

Gradle needs a JDK 21 or newer: 17 builds the app, but fails the test that one delete removes a
whole emoji. If `java` is not on your path, point `JAVA_HOME` at Android Studio's bundled one
first, for example `C:\Program Files\Android\Android Studio\jbr`.

On an emulator the on-screen keyboard stays hidden while a hardware keyboard is attached. Turn
on "Show on-screen keyboard" in the system's physical keyboard settings to see LeeBoard. Then
open the Leeဘုတ် app and follow the two setup buttons.

**Signing a release.** The key is kept out of the repository. Put a `keystore.properties` beside
`settings.gradle.kts` (git ignores it):

```
storeFile=/path/to/upload.jks
storePassword=…
keyAlias=…
keyPassword=…
```

With that file `assembleRelease` writes a signed `app-release.apk`. Without it the build still
works and the APK comes out unsigned.

**Versions.** Android Gradle Plugin 8.13.2, Kotlin 2.3.21, Gradle 8.14.9. The app compiles against
and targets Android 16 (API 36) and runs from Android 8 (API 26). It has no library dependencies;
the tests use JUnit and org.json.

**CI.** `.github/workflows/ci.yml` retrains the model and fails if the result differs from the
one in the repository, then runs the tests, lint and the release build.

**Landing page.** `.github/workflows/pages.yml` publishes `site/` to GitHub Pages whenever it
changes on `main`. It is served at `leeboard.ayoe.me`, which takes two settings made once and
kept outside the repository: the custom domain in the repository's Pages settings, and a `CNAME`
record for `leeboard` pointing at `ant-is-always-busy.github.io` where the domain's DNS is kept.
To look at the page before pushing, serve the folder: `python -m http.server --directory site`.

## Layout of the code

| Path | What it is |
| --- | --- |
| `engine/` | Pure Kotlin, no Android code, tested on the JVM. `SwapEngine` decides what happens after each keystroke, `NounTagger` tells it which words are nouns, and `TypingSession` keeps what has to be remembered between keys: undo, king mode, the ေ that is waiting for its consonant. |
| `app/src/main/assets/dictionary.json` | Every swap, suggestion, king word and protected word. Edit this to change what LeeBoard says. |
| `app/src/main/assets/nouns.json` | The noun list the tagger is trained with, the particles that end a sentence, and what a noun becomes. |
| `app/src/main/assets/tagger.txt` | The noun tagger's model. Written by `tagger/train.py`: do not edit it by hand. |
| `app/.../LeeBoardService.kt` | The input method. Hands each key to the session, which edits the field through it, and shows the result on the toolbar. Reads the dictionary off the main thread. |
| `app/.../CursorWatch.kt` | Tells a cursor the user moved from one that only followed the keyboard's own typing. |
| `app/.../KeyboardView.kt`, `KeyLayout.kt` | The keys and the toolbar, built in code, and what is on each key. The toolbar moves: a swap is crossed out, arrowed and ringed stroke by stroke, the crown drops in, the chips answer a tap. The keys only tick under the finger. Android's "remove animations" and touch-feedback settings switch both off. |
| `app/.../Doodle.kt` | The hand-drawn look: wobbly key outlines, pen strokes that can be drawn along their length, dotted paper and the fonts. |
| `app/src/main/assets/fonts/` | Padauk for Burmese and Gochi Hand for everything else. |
| `app/.../MainActivity.kt` | The app: a five-page intro (what it does, what it will not do, turning it on, trying it). After the first run it opens on the last page. |
| `app/.../res/values/strings.xml`, `values-my/strings.xml` | All the words in the app and on the keyboard, in English and Burmese. The app follows the phone's language, or the one picked for it under Android's per-app language setting (Android 13 and later). |
| `app/src/test/` | Tests on the shipped files: that they load, that every key press is safe, that everything the dictionary waits for can be typed, and that the tagger clears its bars when every test message is typed key by key. |
| `tagger/` | Where the model comes from: labelled sentences (`data/`), the rules they follow (`labelling.md`) and `train.py`, which trains the model and compares it with the noun list on its own. |
| `site/` | The landing page, the privacy policy, the icon and the picture shown when a link to the page is shared. |

## The dictionary

`dictionary.json` has seven lists:

- `address_terms` and `fixed_phrases`: rows of `triggers` and one `replacement`.
- `next_word_triggers`: phrases that are left alone and followed by `suggestions`.
- `suggestions`: the three words offered after those phrases.
- `king_words`: swear words that crown the user when typed by hand.
- `protected_words`: words LeeBoard keeps well away from: ဘုရား, ဘုရားသခင်, ဘုန်းကြီး, တရား and
  ဗလီ. Nothing is swapped in a sentence that mentions one, by any rule. A sentence runs to the
  next `။`, `?`, `!` or new line.
- `protected_exceptions`: everyday words that only contain a protected word: မတရားဘူး, တရားဝင်
  and တရားရုံး. They do not switch swapping off, and are themselves left as typed.

Two optional flags on a row:

- `"standalone": true` makes a trigger fire only as a whole word, when a space or punctuation
  mark is typed after it. Use it for short triggers that also appear inside longer words, such
  as ဟုတ် inside မဟုတ်ဘူး.
- `"keep_before_address": true` restores the row's original text when an address term follows
  it, so `ဟုတ်ကဲ့ အစ်ကို` becomes `ဟုတ်ကဲ့ မေလိုး`.

## The noun rule

What counts as a noun is decided by the tagger, a model in `tagger.txt` that labels every syllable
of the sentence from the syllables around it. It leaves alone:

- words that only look like a noun: သွား in `ဈေးသွားမယ်`, နွေ inside `တနင်္ဂနွေ`;
- fixed expressions such as `လက်ခံ`, `စိတ်ဆိုး` and `နားလည်`;
- words that say when: `မနက်`, `ညနေ`, `၉နာရီ`;
- pronouns, names, religious words, peoples and languages, and words used to address someone;
- any word it does not know. A name it has never seen looks like a noun from where it stands in
  the sentence, so a noun is only swapped if it is in the noun list or turned up as a noun at
  least twice in training.

`tagger/labelling.md` has the full rules.

`nouns.json` has three parts:

- `nouns`: 4,335 common nouns. The tagger is trained with them and carries its own copy, so
  editing this list changes nothing until the model is retrained.
- `sentence_enders`: particles such as တယ်, မယ်, လား, တာ and နဲ့. The rule fires when one is
  completed, or when `။`, `?`, `!` or the return key is pressed. The list is long on purpose: a
  message sent with an app's own send button never tells the keyboard it is over, so nouns typed
  after the last of these particles are missed.
- `replacement`: what a noun becomes.

How it behaves:

- Each sentence is rolled for once, against the intensity level. If the roll hits, every noun in
  the sentence is swapped, including nouns typed after the roll.
- In a run of nouns written together only the first one the tagger knows is swapped, and the
  longest it knows: `ဖုန်းအားသွင်းကြိုး` becomes `လီးအားသွင်းကြိုး`.
- Fixed phrases and address terms come first, then king mode. A king's sentence is left alone.
- Greetings, well-wishes and LeeBoard's own lines are never touched.
- Backspace straight after puts the whole sentence back, and the rest of that sentence is left
  alone.

### Teaching it

To teach the tagger a word or correct a habit of its, add or fix sentences in
`tagger/data/train.txt` and run `python tagger/train.py --write`. That retrains the model in
under a minute, prints how it scores, and rewrites `tagger.txt` and the file the engine's tests
compare it with. Then run the unit tests: they type every test message on the keyboard key by
key and fail if the tagger has dropped below its bars.

The 28,795 training sentences were written and labelled by a language model following
`labelling.md`: chat messages, film dialogue, phrase-book sentences, lists of names, and
sentences built around words that are easy to get wrong. No person has checked them.

### How well the tagger does

A swap is right if it starts where a noun starts. The first three rows come from typing every
message on the keyboard, key by key, with only the noun rule switched on and at full strength.

| Test messages | Nouns found | Swaps that are right | Messages with a wrong swap |
| --- | --- | --- | --- |
| 492 chat messages a language model wrote (`eval-natural.txt`) | 97% | 99.5% | 0.4% |
| the same, sent with the app's own send button | 95% | 99.7% | 0.2% |
| 534 sentences people wrote, from Tatoeba (`eval-human.txt`) | 76% | 93% | 3.8% |
| 550 lines of film subtitles, looked at only once | 73% | 86% | 8.5% |
| the same subtitles with the noun list alone, no tagger | 72% | 62% | 28.5% |

The last two rows are the honest ones. On text people wrote, the tagger finds about three nouns
in four and makes a wrong swap in roughly one message in twelve. Its mistakes there are mostly
names that begin with an everyday noun (ဆိုင်မွန်), a title joined to a name, and a family word
used to call someone. The subtitles are not in the repository, because their licence is unclear.

The first 358 nouns of the list were written by hand. The rest come from the Burmese entries of
[Wiktionary](https://en.wiktionary.org), taken from the [kaikki.org](https://kaikki.org) extract
and used under CC BY-SA 4.0. Only entries that are nouns and nothing else were kept. Religious
terms, names of peoples and languages, words for groups of people, letter names and dialect words
were removed, so that the noun rule does not turn into an insult aimed at anyone in particular.

## Known limitations

- **The tagger's training sentences were written and labelled by a language model**, and so
  were two of its three test sets. See the table above for how it does on text people wrote.
- **The app's own send button.** The keyboard only learns that a message is over from its own
  return key. Sent with an app's button, a message keeps any standalone trigger at its very end
  (ဟုတ်, ရတယ်, ညီ, အဘ, အမ need a space or punctuation mark after them) and any noun typed after the
  last sentence-ending particle.
- **Protected words work from the moment they are typed.** A swap made earlier in the same
  sentence, before the word appeared, stays. And a protected word is matched wherever its
  letters occur, unless the word around it is listed in `protected_exceptions`: `မတရားတာ`
  (the unfairness) still switches swapping off for its sentence because of တရား.
- **Typing order.** ေ is typed before its consonant, and medials after, as on other Burmese
  keyboards. Typing ေ after the consonant is not supported.
- **Passwords with ေ in Chrome.** Once a password box on a web page holds ေ, Chrome (seen in
  version 151) loses track of the cursor a second or two later: the next letter can land in the
  wrong place, and one delete can empty the box. It happens with letters sent in the plainest
  way an Android keyboard can send them, and with a hardware delete key, so LeeBoard cannot
  work around it. Text, email and address fields in Chrome are not affected.
- **A phone turned on its side** gets shorter keys, so that the keyboard leaves room for what is
  being typed. On a screen 320 dp tall it still covers about two thirds.
- **A narrow phone.** Ten keys across a screen 320 dp wide are 28 dp each. ဪ, the widest letter,
  is drawn small to fit, and the hint that it has ဩ behind it is left off.
- **Large text.** Key labels follow the system's font size up to 1.15 times, and the toolbar up
  to 1.3 times. Past that they stop growing, because the keys cannot.
- **The key layout follows Gboard's Myanmar keyboard** (version 17), on the letter and shift
  layers. The `၁၂၃` symbol layer is LeeBoard's own and much smaller than Gboard's. One key has
  something behind it when held: ဪ types ဩ.
- **Undo after ဟုတ်ကဲ့ + address term** restores `လီးပဲ အစ်ကို`, the text as it stood before
  the second swap, and not `ဟုတ်ကဲ့ အစ်ကို` as typed.
- **No English layer.** The `abc` key switches to your next system keyboard.
- **The noun list has not been read through by a person.** Most of it was filtered from
  Wiktionary by rule, so expect a few odd entries.

## Privacy

LeeBoard asks for no permissions, sends nothing anywhere and keeps only its own settings. The
policy to publish with the app is `site/privacy.html`.

## Contributing

Profanity is welcome. Slurs aimed at ethnicity, religion, gender or disability are not, so the
project stays a joke about swearing.

## Licence

Not chosen yet for the code.

- `nouns.json` contains words taken from Wiktionary and is under CC BY-SA 4.0 whatever the
  code's licence turns out to be, and so is `tagger.txt`, which carries a copy of that list.
- `tagger/data/eval-human.txt` is made of sentences from [Tatoeba](https://tatoeba.org), used
  under CC BY 2.0 FR, with noun labels added.
- The letter လ in the launcher icon is an outline from Noto Sans Myanmar. The keyboard's fonts,
  Padauk and Gochi Hand, ship in `assets/fonts/`. All three are under the SIL Open Font License;
  the two licence files sit beside the fonts.

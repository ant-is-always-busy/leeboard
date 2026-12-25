# Labelling rules for the noun tagger's data

Every line is one message as someone would type it in a chat: colloquial, spoken-style Burmese
(တယ်, ဘူး, မယ်, ပြီ, လား, လဲ, နော်, ပေါ့, ကွာ), never literary Burmese (သည်, ၏, ၌, သော). Unicode
only, never Zawgyi.

Three marks go straight into the text, with no spaces added around them. Everything else is left
unmarked.

## `[ ]` a common noun, used as a noun

A thing, place, animal, food, body part, tool, job, idea or loanword: `[ကား]`, `[ဈေး]`, `[ခွေး]`,
`[ဖုန်း]`, `[ပြဿနာ]`, `[ဆရာဝန်]`. Family words count when they are talked about and not spoken to:
`ငါ့[အမေ]လာမယ်`.

- Mark the whole noun as one piece, compounds included: `[ထမင်းဆိုင်]`, `[လက်ဖက်ရည်]`,
  `[ကျောင်းသား]`.
- A noun built from a verb with မှု, ချက်, ရေး, ခြင်း, စရာ or သူ is a noun, marked whole:
  `[ချိန်းချက်မှု]`, `[ကျန်းမာရေး]`, `[သဘောတူညီချက်]`, `[စားစရာ]`.
- Leave outside the mark: plural တွေ and များ, the endings လေး and ကြီး when they only mean small
  or big (`[ခွေး]လေး`, `[အိမ်]ကြီး`, but `[ကလေး]`), particles (က, ကို, မှာ, နဲ့, ရဲ့, ဆီ), ဒီ and
  အဲဒီ, numbers and their classifiers (`[ကား]နှစ်စီး`), and describing words (`[အင်္ကျီ]အသစ်`).
- The object or subject of an ordinary verb is a noun even when written joined to it:
  `[ထမင်း]စား`, `[ရေ]ချိုး`, `[ကား]မောင်း`, `[အလုပ်]လုပ်`, `[စကား]ပြော`, `[ခေါင်း]ကိုက်`,
  `[ဗိုက်]ဆာ`, `[မိုး]ရွာ`.
- A word that is sometimes a noun is marked only when it is one here: `[သွား]နာတယ်` (tooth) but
  `ဈေးသွားမယ်` has unmarked သွား (go); `[နေ]ပူတယ်` (sun) but `အိမ်မှာနေတယ်` (stay);
  `[တောင်]ပေါ်တက်မယ်` (mountain) but `သူတောင်မလာဘူး` (even).

## `{ }` a noun-shaped piece of a fixed expression

The first part of a verb or set phrase that was a noun once but, in this expression, no longer
names that thing. Mark only that part.

`{လက်}ခံ` (accept), `{နား}လည်` (understand), `{နား}ထောင်` (listen), `{စိတ်}ဆိုး`, `{စိတ်}ပူ`,
`{စိတ်}ညစ်`, `{စိတ်}ဝင်စား`, `{သဘော}တူ`, `{သဘော}ကျ`, `{ဝမ်း}သာ`, `{ဝမ်း}နည်း`, `{သတိ}ရ`,
`{သတိ}ထား`, `{ဂရု}စိုက်`, `{အား}ကိုး`, `{အား}နာ`, `{မျက်နှာ}ပူ`, `{လမ်း}လျှောက်`, `{အဆင်}ပြေ`,
`{အရေး}ကြီး`, `{ကျေးဇူး}တင်`, `{ဂုဏ်}ယူ`, `{အိမ်ထောင်}ကျ`, `{ခေါင်း}မာ` (stubborn).

The test: if the sentence is about the thing itself (a hand, an ear, a road), it is `[ ]`. If the
whole expression means something else, it is `{ }`. So `[လက်]နာတယ်` but `{လက်}ခံတယ်`;
`[လမ်း]ပိတ်နေတယ်` but `{လမ်း}လျှောက်မယ်`.

## `< >` words LeeBoard never touches

- Names of people, with their title: `<ကိုအောင်>`, `<မသီတာ>`, `<ဦးဘ>`. Foreign names written in
  Burmese too: `<တွမ်>`, `<မေရီ>`, `<ဂျွန်>`.
- Names of places, brands and apps: `<ရန်ကုန်>`, `<မန္တလေး>`, `<ဖေ့စ်ဘုတ်>`. A common noun beside
  one is marked on its own: `<ရန်ကုန်>[မြို့]`.
- Religious words: `<ဘုရား>`, `<ဘုန်းကြီး>`, `<ဘုရားကျောင်း>`, `<ဗလီ>`, `<တရား>`.
- Peoples, nationalities and languages: `<မြန်မာ>`, `<တရုတ်>`, `<အင်္ဂလိပ်စာ>`.
- Words used to call someone or to speak of them politely: `<အစ်ကို>`, `<ညီမလေး>`, `<ဦးလေး>`,
  `<အဒေါ်>`, `<ဆရာ>`, `<ဆရာမ>`, `<အန်တီ>`. A family word is `< >` when it calls the person
  (`<အမေ> ထမင်းစားပြီးပြီလား`) and `[ ]` when it speaks about them.

## Never marked

- Pronouns and question words: ငါ, မင်း, သူ, သင်, ကျွန်တော်, ကျွန်မ, နင်, ဒါ, အဲဒါ, ဘာ, ဘယ်သူ,
  ဘယ်မှာ.
- Words that say when: ဒီနေ့, မနက်ဖြန်, မနေ့က, အခု, ညက, ခဏ, and a number with its unit or its
  counting word (၃ရက်, နှစ်နာရီ, တစ်ယောက်, ပထမဆုံးအကြိမ်, ၁၀ရာခိုင်နှုန်း).
- Words that say where, beside a noun or on their own: အပြင်, အထဲ, အပေါ်, အောက်, ရှေ့, နောက်,
  ဘေး, နား, ကြား.
- Words that say how much: အများကြီး, နည်းနည်း, အားလုံး, အကုန်, တချို့.
- A colour or a quality standing in for a thing: အနီ, အသစ်, အကြီး.
- Calls and noises: အိုး, ဟေ့, အေး, အင်း, ဝိုး, ဟာ, အိုကေ.
- Verbs, describing words, adverbs and particles, whatever they look like.
- Clauses turned into nouns with တာ, တဲ့ဟာ or ဖို့.
- Latin letters and digits.

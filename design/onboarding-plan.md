# First-launch onboarding, version 6: the whole flow

Try it: `design/onboarding-prototype.html`. The user approved the demo and its look (version 5); this version carries it
through every screen and waits for their go-ahead to build. Version 4 (plain white, two small examples) was too simple: the user asked for a rich
glass gradient and a demo of everything the bot can do, on the phone's own screen.

## The idea

One sentence, five apps, one unbroken move, 28 seconds, with Skip always there.

"My flight is tomorrow morning. Get me ready."

| Seconds | On screen | What it shows |
|---|---|---|
| 0 to 3.5 | The cursor wakes and hears the request | You just talk |
| 3.5 to 7.5 | Finds the airline's mail, reads 7:10 AM and carries it along | Reads your mail |
| 7.5 to 10 | 7:00 becomes 4:30, worked out from the flight | Sets your alarm |
| 10 to 14 | Turns down the $9 shuttle as too late, picks the $24 cab | Compares prices |
| 14 to 16.5 | Types the answer to Mom | Writes for you |
| 16.5 to 19 | Stops, shows both, waits for a finger | Asks before it pays |
| 19 to 21.5 | Do Not Disturb, battery saver, Bluetooth | Changes settings |
| 21.5 to 26 | Five apps fold into one checklist, "Do this before every flight" | Repeats it on its own |
| 26 to 28 | Night has become morning. Get started | |

Each thing shown is in the app's README or CHANGELOG. "Before every flight" is a routine that starts from a calendar event.

## The screens after the demo

| Screen | What happens |
|---|---|
| Pick one | Three free tasks, the same as the app has now. The one tapped becomes the request and travels along. |
| One switch first | One whole settings screen, drawn at normal size and standing still; only the cursor moves, to the row, the switch, then Allow, each step with its number. 7.6 s a round, two rounds, then it rests. The full Accessibility text stays, each part under a short heading. |
| Android's own screens | The person taps these. Drawn plainly here; the real ones differ by brand. |
| One more yes | Website copies only, after Android refuses: three dots, Allow restricted settings. |
| Working, Done | The bot does the task, then shows one large number and what it found. The numbers here are samples. |
| All set | The blue mic button, as on the home. |

## The better-voice offer

It lives in the mic button and never on top of another request. Tap: "I can hear you better", the language, its size,
Not now or Get it. Get it: the button they tapped turns into a ring that fills around the mic, and they can already talk.
Ready: the ring closes, a check, "I hear you better now". Stopped: "It goes on from where it was", Go on. Not now: straight
to listening, and not asked again for that language.

### Suggested, not approved: ask which languages they speak

Not in the prototype yet. The voice session measured it on 2 second recordings: Telugu is recognised in about 39 of 40
when the person has named their languages, and in 23 to 28 of 40 when the app guesses among all of them. Most commands are
that short.

It would sit inside the offer, not on a first-launch screen: the mic opens into a few language names common where the phone
is, in their own script; tap one or more, and Get it shows one size for all of them. "Not now" still goes straight to
listening. This would replace most of the one-by-one offers per language.
Code: `VoicePacks.around()`, `nameOf` / `ownNameOf`, `megabytesFor(codes)`, `choose(codes)`, `downloadFor(codes)`. A plain
version exists in Settings, `VoiceLanguagesDialog`.

## Every screen size, light and dark

- Real layouts, not one scaled picture: 320x568, 360x800, 412x915, on its side, open foldable, tablet, and large text.
  Content scrolls and buttons stay in view. On its side, a phone puts the buttons beside the words.
- The demo is a picture, so Android's text size does not change it, but its spacing follows the screen's height.
- Light: night turns to morning. Dark: it stays night. Panels, text, buttons and the drawn settings follow the theme.

## Rules

- The background is a sky seen through ribbed glass. It goes from night to dawn as the work gets done, and the glass
  goes flat while there is something to read. It is drawn by a small program, so it is not a picture file.
- App screens are frosted glass over that sky. No other decoration: no icons, sparkles or floating shapes.
- The cursor is the only character. It moves to do something, then rests.
- The user's finger is a separate round mark, seen only where the user decides.
- Reduced motion: nine held pictures of the same story, 2.4 seconds each.

## Who it is for (assumptions, for the user to correct)

- **Curious and impatient, about 24.** Saw it in a video. Wants to see it do something within five seconds.
- **Busy, about 40.** Ten small phone chores a day. Needs to know nothing is sent or paid behind their back.
- **Unsure with settings, about 60.** Needs large text, one step at a time and a way back.

## Font

The third pin uses **Aeonik** (CoType Foundry). It is paid, and its app licence covers store apps, not the website
download. Used instead: **Rethink Sans**, SIL Open Font License, about 28 KB compressed. No rupee sign, Korean or
Arabic; Android fills those in from the phone's own fonts.

## Building it in Compose

- The sky is one AGSL shader. AGSL needs Android 13; older phones get a still picture of it drawn from plain gradients.
- The prototype already works this way: the sky is drawn at 96x208, 20 times a second at most, and only the cheap ribs run
  at full size. Panels are plain tints with no live blur, because the sky behind is already soft. While Android's screens
  or a task cover the sky, it is not drawn at all.
- Not measured on a phone yet. If the sky costs too much there, it holds still while the cards move.
- Target: under 200 KB added to the release APK, font included.

## Next, after the yes

- Film the settings steps on the user's phone while they do the taps, and use it to make the drawn steps match a OnePlus.
  Footage stays outside the repository and is deleted after. The drawn steps ship: they weigh almost nothing, follow light
  and dark, and can suit other brands. Accessibility was last seen on, so the user turns it off right before.
- The voice offer comes once per language ("Telugu", about 39 MB). For a language whose voice is not on the phone, the mic
  first says "That sounded like Telugu", "Tap the mic again". "Not now" must count for that language only; check it.
  Code: `VoicePackUi.tag`, `VoicePacks.packFor(tag)?.language`, `VoicePacks.nameOf(code)`, `VoicePacks.megabytes(tag)`.
  Merge `feat/combined-app` (c9dfa8d or later) before editing `LiveDock.kt` and `VoicePackUi.kt`.

## Built

- The first run (`ui/setup/`), and the same look across the whole app: one sky behind every page, glass cards, the
  near-black pill, blue switches, the cards and the edge glow over other apps, the paywall, widgets.
- Agreed and done: `MainActivity.kt` no longer shows `SiteOnboarding` before `SetupScreen`; `SettingsStore.kt` has
  `introSeen`, so the demo plays on the very first open only.
- After the user saw the zooming settings steps: "too zoomed in". They are now a whole, still screen. The prototype
  still shows the old close-ups.
- Size: +138 KB for a phone's APK (13,979,471 to 14,117,747 bytes), under the 200 KB limit.

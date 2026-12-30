# First-launch onboarding, version 5: the demo

Watch it: `design/onboarding-prototype.html`. The first-launch demo and the "Get started" screen it ends on. The rest
follows once the user says yes. Version 4 (plain white, two small examples) was too simple: the user asked for a rich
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
- Real background blur is costly on a Snapdragon 695 and is not needed: the sky is already soft, so a panel can draw a
  paler copy of the sky behind itself. Draw the sky at a third of the screen's size and scale it up.
- Not measured on a phone yet. If the sky costs too much there, it holds still while the camera moves.
- Target: under 200 KB added to the release APK, font included.

## Next, after the yes

- The other screens in this look: pick a first task, one switch, watch, done.
- Turning on the setting: a few seconds, filmed on the user's phone while they do the taps, nothing private in frame.
  Other brands need a drawn version. Accessibility was last seen on, so the user turns it off right before recording.
- The better-voice offer on the mic button: offer, downloading, ready, stopped, not now. It comes once per language, so
  it names the language and its size ("Telugu", about 39 MB). For a language whose voice is not on the phone, the mic
  first says "That sounded like Telugu. Tap the mic again", and the next tap shows the offer. "Not now" must therefore
  count for that language only; check that it does when building.
  Code: `VoicePackUi.tag`, `VoicePacks.packFor(tag)?.language`, `VoicePacks.nameOf(code)`, `VoicePacks.megabytes(tag)`.
  Merge `feat/combined-app` (c9dfa8d or later) before editing `LiveDock.kt` and `VoicePackUi.kt`.

## To agree first

- `MainActivity.kt`: stop showing `SiteOnboarding` before `SetupScreen`.
- `SettingsStore.kt`: one "intro seen" flag.

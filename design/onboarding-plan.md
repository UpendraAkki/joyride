# First-launch onboarding, version 2

Watch it: `design/onboarding-prototype.html`.

## What changed from version 1

| | Version 1 | Version 2 |
|---|---|---|
| Screens in all | 11 | 6, plus one for the website copy |
| Settings asked for | 2 | 1, and only after a task is picked |
| Task list | shown twice | shown once |
| Intro | talks about itself | shows chores piling up and being done |
| Demo | one story | three short stories in different apps |
| Feel | separate pages | one shot: the cursor never leaves the screen |

## The flow

| # | Screen | Copy | Motion | Time | Way past it |
|---|---|---|---|---|---|
| 1 | **Hello**, first launch only | "Your phone is full of little jobs." then "Say it once. I'll do them." then "Just say it. I'll do it on your phone." | The cursor wakes in the dark and the blue opens out of it. Five chores drop in, it taps each one done, then settles. | 8 s, then waits | Skip, or tap anywhere to jump to the end |
| 2 | **Show me** | "Checks the weather. Moves the alarm." / "Compares, so you don't have to." / "Asks you before it sends." | Three stories with bars on top. The button stays in one place throughout. | 5 s each | "Let me try" works from the first frame; tap to jump a story |
| 3 | **Pick one** | "What should I do first?" | The blue shrinks back into the cursor and the page turns light. | their pace | "Look around first" goes to the home |
| 4 | **One switch** | "One switch first." with how long it takes | A small looping picture of the exact taps in Android's settings. | their pace | "Not now" |
| 5 | **Watch** | the pill says each step | The bot does the picked task on the phone. | the task | Stop |
| 6 | **Done** | what it found, then "Tap the blue button any time" | Confetti, happy eyes. The remaining free tasks are one tap away. | their pace | "Look around" |

## Settings

- **Accessibility is the only one.** It is asked for after a task is picked, so the reason is on
  screen, and the task starts by itself once the switch is on.
- **Notification access is not asked for here.** Nothing in the first run needs it. It should come up
  the first time someone asks for something that reads notifications.
- **The time is said up front:** a minute or two from a store, a few minutes from the website.
- **The full disclosure stays:** what is read, when, that it goes to the AI they chose, and what always
  waits for them. The prototype shortens the wording; the app keeps its present text, because Google
  Play requires it.
- **Website copy only:** Android 13 and up blocks the switch once for apps from a file. That gets its
  own page, one step at a time, shown only after Android has actually said no.

## References (Pinterest, opened and watched)

- [Wise](https://in.pinterest.com/pin/1110770695658634160/): bars on top, stories change, the button never moves.
- [Qalta](https://in.pinterest.com/pin/1110770695649130509/): loose items stream into one character; one short line per scene.
- [Runmo](https://in.pinterest.com/pin/1110770695660417745/): the splash becomes the first page with no cut.
- [PhonePe](https://in.pinterest.com/pin/1110770695651303427/): small staggered springs, lots of empty space.
- [Ahead](https://in.pinterest.com/pin/1110770695660619881/): a character that blinks and reacts carries the flow.
- Mobbin, [Natural AI](https://mobbin.com/flows/ff3a50c0-631b-4682-8553-1b62bf1d2e20): value first, permissions last.

## Building it

- Drawn in Compose with what is there: `EyeCursor`, `Motion`, `Confetti`, `BigButton`, `ControlSteps`.
- No video, image sequences, fonts or animation library. Budget: under 200 KB on the release APK,
  measured against a build of the commit before.
- Moving things are read in the draw or layer phase only, so nothing recomposes per frame.
- Reduced motion: every screen shows its last frame at once and nothing advances by itself.
- English, Korean and Arabic; the stories do not mirror, the pages around them do.

## Changes needed outside the onboarding files (to agree first)

- `MainActivity.kt`: stop showing `SiteOnboarding` before `SetupScreen`.
- `SettingsStore.kt`: one "intro seen" flag.

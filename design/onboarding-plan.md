# First-launch onboarding, version 4: the look

Watch it: `design/onboarding-prototype.html`. Only the first screen and the move out of it. The rest
follows once the user says yes to this look. Versions 1 to 3 were turned down; version 3 for floating
objects, gradients and the font.

## The idea

The first screen is the product working: a request, a real alarm, and the cursor changing it. Then it stops.

## Rules

- White page, ink, one grey. Blue only means "on" or "yours".
- One thing to look at per screen, and it is real phone interface, not a picture of an idea.
- Only the cursor moves, only to do something. It travels, taps, the thing changes, it rests. No bounce,
  no bobbing, no particles. At rest it blinks about every five seconds.
- Its character is in its eyes: asleep until spoken to, looks where it is about to go, looks at you when it needs you.
- Left-aligned text, sentence case, medium weight.
- The page scrolls once between screens, and the button just tapped becomes the next request.

## Who it is for (assumptions, for the user to correct)

- **Curious and impatient, about 24.** Saw it in a video. Wants to see it do something within five seconds.
- **Busy, about 40.** Ten small phone chores a day. Needs to know it works across their apps, and that nothing is sent behind their back.
- **Unsure with settings, about 60.** Set up by a child, or careful alone. Needs large text, one step at a time and a way back.

So: something real happens in the first three seconds, the second screen is about being asked first, text is
17 px or larger, and every page can be left.

## Font

The third pin uses **Aeonik** (CoType Foundry), as its Behance page says. It is paid. Its app licence is per app
and covers apps from Google Play, the App Store or the Windows store; the website download would need their written permission.

Used instead: **Rethink Sans**, SIL Open Font License, free to bundle. Weights 400 to 700 with Latin letters come to
50 KB, about 28 KB compressed. It has no rupee sign, Korean or Arabic; Android fills those in from the phone's own fonts.

## The flow (unchanged)

1. Intro and short demo, first launch only: the alarm, then the message that waits for a yes.
2. Pick a first task.
3. One switch, Accessibility, explained and shown. The website copy gets one extra step after Android refuses.
4. Watch the task, then the result.

## Next, after the yes

- The other screens in this look.
- Turning on the setting: a few seconds, cropped to the row that matters, following the cursor. Filmed on the
  user's phone while they do the taps, nothing private in frame. Footage shows OnePlus only, so other brands
  need a drawn version.
- The better-voice offer on the mic button: offer, downloading, ready, stopped, not now.
- Build in Compose. Target: under 200 KB added to the release APK, font included.

## To agree first

- `MainActivity.kt`: stop showing `SiteOnboarding` before `SetupScreen`.
- `SettingsStore.kt`: one "intro seen" flag.

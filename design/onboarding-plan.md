# First-launch onboarding, version 3

Watch it: `design/onboarding-prototype.html`.

## What the look follows

The three pins the user chose:

- [Nexora](https://in.pinterest.com/pin/1146799492654035178/) (video): inflated gradient characters with plain eyes, one of them huge and cropped by the edge, small things floating around, screens that glide and blur.
- [Talkingo](https://in.pinterest.com/pin/987343918334652417/): pale blue page, characters in many sizes, black speech bubbles, two-line bold headline, black pill button.
- [Dayo](https://in.pinterest.com/pin/558587160057804612/): white space, soft glowing shapes at the corners.

The motion follows the playbooks in the user's auto-video-editor project (read only): one shape becomes
the next, things arrive already moving and settle on a spring, blur follows speed, a press squashes and
rings, nothing rests completely still. The dark, cinematic side of those playbooks is not used.

What stays ours: the pearl cursor is the one character, Joyride blue leads, near-black pill for its words,
the system font, no yellow.

## What changed from version 2

| | Version 2 | Version 3 |
|---|---|---|
| Look | flat cards, a small cursor hopping between them | one big soft shape at a time, the cursor up to 250 px |
| Change of scene | fades | the shape itself turns into the next one |
| Intro and stories | two screens, 24 s | one film, under 16 s |
| Way past it | Skip | "Get started" is there from the first second |
| Headline length | up to 8 words | 6 words or fewer |

## The flow

| # | Screen | Copy | What moves |
|---|---|---|---|
| 1 | **Intro**, first launch only | "I do things on your phone." | A bead drops, bounces and fills up into the cursor. Things from a phone pop out around it. |
| | | "Checks the rain. Moves your alarm." | They merge into a raining cloud; a tap squashes it into a clock whose hands turn back 15 minutes. |
| | | "Compares prices. Finds the cheapest." | The clock splits into three prices. Two get knocked off the page, the cheapest fills it. |
| | | "Always asks before it sends." | The price stretches into a message, waits for "Yes", then shoots off. |
| | | "Just say it. I'll do it." | Everyone comes back. |
| 2 | **Pick one** | "What should I do first?" | The cursor leans in over the top edge and looks at the cards. |
| 3 | **One switch** | "Flip one switch." with how long it takes | The cursor pushes a big switch across. |
| 4 | **Extra yes**, website copy only | "One more yes." | A padlock springs open. |
| 5 | **Watch** | the pill says each step | The bot does the picked task on Android's own screens. |
| 6 | **Done** | what it found | The number fills up like water, confetti, the other free tasks. |

## Settings

- **Accessibility is the only one.** Asked for after a task is picked; the task starts by itself once it is on.
- **Notification access is not asked for here.** Nothing in the first run needs it.
- **The time is said up front:** a minute or two from a store, a few minutes from the website.
- **The full disclosure stays.** The prototype shortens the wording; the app keeps its present text, because Google Play requires it.
- **Website copy only:** Android 13 and up blocks the switch once for apps from a file. The extra page shows only after Android has said no.

## Building it

- Every soft shape is a few rounded rectangles in one path with a radial gradient and a highlight, drawn in one Compose `Canvas`. The big shape is always four of them, so any shape can turn into any other.
- `EyeCursor`, `Motion`, `Confetti`, `BigButton` and `ControlSteps` are reused.
- No video, image sequences, fonts or animation library. Budget: under 200 KB on the release APK, measured against a build of the commit before.
- Moving things are read in the draw or layer phase only, so nothing recomposes per frame. Soft shadows are radial gradients, not blurs. Text blur needs Android 12; older phones get the same move without it.
- Reduced motion: every screen shows its last frame at once and nothing advances by itself.
- English, Korean and Arabic; the film does not mirror, the pages around it do.

## To agree first

- Eyes on the small things as well, or only on the cursor (a switch in the prototype's side panel).
- `MainActivity.kt`: stop showing `SiteOnboarding` before `SetupScreen`.
- `SettingsStore.kt`: one "intro seen" flag.

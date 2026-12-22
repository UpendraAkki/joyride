# Plan: a free, fully automatic AI phone agent on Google Play (checked Dec 18 2026)

**Goal:** the app does what Joyride does. You say a task, and it opens apps, taps, scrolls and types for you.
It runs on the AI people already have (ChatGPT, Claude, Gemini, free options included), and Google Play accepts it.

## The answer in one line

Ship it as a **verified accessibility tool**: a hands-free, voice-first way to operate the phone, built for people who
can't easily see or touch the screen. Play allows a verified accessibility tool to act on its own. Apps doing exactly
this are on Play today.

## Why this works: Play's rule, and apps already approved under it

[Play's AccessibilityService policy](https://support.google.com/googleplay/android-developer/answer/10964491) bans
using Accessibility to "autonomously initiate, plan, and execute actions or decisions". It exempts verified
accessibility tools, when this is "the app's core purpose of assisting people with disabilities".
"Voice-based input systems for motor impairments" are named as eligible. A general assistant aimed at everyone is not.

Live on Google Play (checked Dec 18 2026):

| App | What it does | Positioning | Last updated |
|---|---|---|---|
| AI Assistant: Agentic Control (`me.blindgram.assistant`) | Reads the screen and does tasks in other apps. Works with Claude, ChatGPT or Gemini (account login or API key). Confirms before sending, calling, paying or deleting | "Made for everyone, with accessibility features designed especially for blind and low-vision people" | Dec 16 2026 |
| Handy AI (`com.claudeagent.phone`) | Taps, types and swipes for you, with your own Claude key. TalkBack support, Easy Mode, spoken steps | "people who are blind, have low vision, or have a motor impairment" | Nov 10 2026 |
| Screen Operator (`io.github.android_poweruser`) | Vision models operate any app | General | Nov 12 2026 |

## Bring your own AI: the routes each provider allows

| AI | How the user connects | Cost to the user |
|---|---|---|
| **Gemini** (default free option) | Free API key from Google AI Studio, pasted once (guided in the app) | Free tier |
| **ChatGPT** | OpenAI's official [Sign in with ChatGPT](https://developers.openai.com/siwc). Spends the user's ChatGPT plan through the Responses API (images and function tools supported). The docs cover "open-source and locally hosted apps", and our fork is both. Paid or hosted apps use OpenAI's interest form | Their ChatGPT plan |
| **Claude** | Anthropic API key. "Sign in with Claude" (beta, Dec 16 2026) is login only and can't spend subscription usage | Pay as you go |
| **Others** | OpenRouter (has free models), Groq, or a local Ollama or LM Studio server, all through one OpenAI-compatible setting | Free to low cost |

Keys and tokens stay encrypted on the phone (Android Keystore). The phone calls the provider directly, so there's no
server of ours, no running cost, and no user data stored by us.

Do **not** copy the tricks some apps use: borrowed Claude Code or Antigravity logins, or Joyride's borrowed Codex
login and macOS disguise. Those break the providers' terms and can get users' accounts banned.

## The engine: reuse an open-source one (MIT)

Joyride's "brain" is OpenAI Skydive, which only works for ChatGPT Pro and can't be shipped on Play. Replace it.
[OpenPhoneUse](https://github.com/joungminsung/OpenPhoneUse) (MIT, Kotlin, 1,708 unit tests, 94.5/100 on its
31-task benchmark) already has what we need:
- the agent loop (accessibility tree plus screenshot, then tap, type, scroll, switch apps)
- the providers: Sign in with ChatGPT, OpenAI, Claude, Gemini, Grok, OpenAI-compatible servers
- confirmation cards before paying, deleting or sending, and never typing passwords

Its accessibility config already declares `isAccessibilityTool="true"`.

**Recommended:** use OpenPhoneUse's engine and put Joyride's experience on top: voice sessions, the Joy pointer and
ink, the Quick Settings tile, the home-screen widget, the setup flow and auto-ending sessions. Keep both MIT notices.
Decide after running both on a real phone (step 1).

## Combined app (branch `feat/combined-app`, Dec 18 2026)

This one app now builds from this repo, uncommitted.
- **Engine:** OpenPhoneUse's code is the app, taken as a snapshot of upstream `de9fb5d`.
- **From Joyride:** the Quick Settings tile ("Voice task": one tap opens voice input) and its pointer icon. Credits are in `NOTICE.md`, and Joyride's license is in `licenses/`.
- **Removed:** Joyride's Skydive code, and the engine's maintainer-only GitHub automation (`pages.yml`, `labeler`, `CODEOWNERS`).
- **To pull future engine fixes:** add `https://github.com/joungminsung/OpenPhoneUse` as a remote and merge with `--allow-unrelated-histories` at the first commit.

**Rebrand checklist (after naming):**
- `applicationId` and `app_name`.
- The hard-coded `"com.phoneuse"` own-package checks in `AgentLoop`, `RiskJudge`, `RoutineEngine`, `AccessibilityTreeReader` and `IdleWaiter`. They stop the agent acting on itself, so they must change together with the ID.
- The `AGENT_NAME` shown on Sign in with ChatGPT.
- The icons.
- The upstream `README*`, `CITATION.cff` and `SECURITY.md` contacts.

## First live test (Dec 19 2026)

Setup: OnePlus CPH2467, Android 15. The debug APK was built by GitHub Actions (Demo APK workflow) and installed over USB.
Model: free Gemini key, `gemini-flash-latest`.

| Task | What it did on screen | Steps and time | Result |
|---|---|---|---|
| "Start a 1 minute timer" | Used the built-in `set_timer` shortcut, no visible tapping | 1 step, a few seconds | Timer ran |
| "Open the Calculator and calculate 125 × 8 by tapping the buttons" | Opened Calculator, cleared the old sum, tapped 1-2-5-×-8-=, read the display | 2 steps, ~15 s | "125 times 8 is 1,000" ✔ |
| "Open YouTube, search for lofi music, scroll, give the first 3 titles" | Opened YouTube, tapped search, typed, waited, scrolled, skipped an ad | 8 steps, ~55 s | The correct 3 titles ✔ |

While it works, the user sees:
- an orange border
- an orange ring on each tapped button
- a bottom panel with the step list, a Stop button and an "Add instruction…" field

Screen touch is locked while the AI works.

**Fixes this test showed:**
1. **No first-run setup.** The app opens on a dashboard with ChatGPT selected, so a new user's first task fails. Add a 3-screen setup: pick your AI (free Gemini first, with a "Get a free key" link), paste the key, turn on control.
2. **The provider choice is buried** under side menu → Settings. It belongs in that setup.
3. **"Please turn on the accessibility service" is plain text.** It needs to be a button that opens the right Settings page.
4. **Answers stay inside our app.** The YouTube task ended in YouTube and the answer wasn't visible. Speak it (text-to-speech) or show it in an on-screen bubble.
5. **Joyride's look:** add the animated Joy pointer that glides to each tap target, on top of the engine's tap rings.
6. **It prefers background shortcuts** (the timer). That's right for speed. A "show me" setting could make it do tasks visibly when the user wants to watch.

## Second live test: human motion, cursor, model split, setup (Dec 19 2026)

Build `9575b12`, same phone, fresh install, free Gemini key.

What changed in this build:
- **Human motion:** swipes arc like a thumb; scrolls vary start point, reach and speed; taps vary hold time (`HumanMotion.kt`).
- **Live cursor:** an orange pointer glides to each target with a label ("Tap Search", "Type …", "Scroll") before the touch lands (`AgentCursor.kt`). It is hidden from the model's screenshots.
- **Model split (Gemini):** `gemini-flash-latest` decides at low reasoning effort; `gemini-flash-lite-latest` does delegated repetitive work and side calls.
- **Setup:** a two-step first screen (free key, turn on control) with ticks and a Start button.
- **Signing:** debug builds use one fixed debug-only key (`app/demo-debug.p12`), so new builds install over old ones.

| Task | Steps and time | Result |
|---|---|---|
| Fresh install → setup screen → key → control → Start | done by the user | Passed |
| Maps: coffee shops near me, scroll, top 3 with ratings | 5 steps, ~20 s | Correct list ✔ |
| Chrome → wikipedia.org → type "Mount Kilimanjaro" → height | ~24 s | 5,895 m ✔ |
| Play Store: compare top 3 free video editors, then find a YouTube tutorial for the best | 11 steps, ~45 s, two apps | Picked InShot with a comparison table ✔ |

**Testing rule:** never run `uiautomator dump` while the agent works. It suspends all accessibility services, and the run ends with "Accessibility service was turned off". Use screenshots and `dumpsys window` mid-run.

**Not done yet:**
- Real-time talk-while-it-works voice (Skydive style). Today voice is turn-based: speak a task, or add an instruction mid-run from the panel.
- A full long run that installs an app, signs in and edits a video end to end.
- Confirmation, question and hand-off cards exist in the engine but were not exercised in this test.
- A "Turn on control" button inside the chat when control is off (the setup screen has one).

## Third round: cost, speed, voice, minimal UI (Dec 19 2026)

**Decision model: Gemini Flash-Lite is now the default.** Measured on the phone, same kind of Settings task:

| Model | Time per decision | Est. paid cost per step* |
|---|---|---|
| `gemini-flash-latest` | ~4.8 s | ~$0.003 (doubles on Jan 1 2027) |
| `gemini-flash-lite-latest` | ~1.8–2.5 s | ~$0.0012 |

*A step sends ~18.5K input tokens (~16.3K cached) and 15–50 output tokens, so input price decides the cost. Prices from Google's pricing page; which model each `-latest` alias points to was not confirmed. On the free tier both cost $0.

Flash-Lite also finished a vague request ("learn to cook something quick tonight… show me a video") on its own.

**Also in this round:**
- Working view is a small status-bar pill (current step + Stop); glow and pointer no longer blink.
- Approval card is the question plus Deny / Allow.
- Live voice mode (hands-free; approvals stay tap-only; mic pauses while the phone plays sound).
- Natural voice: Piper `en_US-kristin-medium` (public-domain data) run by sherpa-onnx, a 21 MB download from Settings.

**Open items:**
- sherpa-onnx includes espeak-ng (GPL-3.0). Fine while the app is open source; decide before any closed-source release.
- The debug APK grew from 37 MB to 102 MB (native libraries for two ABIs). Trim before release: per-ABI splits and dropping unused libraries.
- Speech-to-text uses Android's built-in recogniser (free). sherpa-onnx can also do offline speech-to-text if needed.
- Live voice and the natural voice are built but not yet heard on the phone.
- Each step still sends ~18.5K prompt tokens; trimming tool descriptions would cut cost further.

## Fourth round: long tasks, no text-to-speech, floating bar (Dec 19 2026)

**Why long tasks stopped midway. Two causes found:**
1. **Flash-Lite ends long tasks early.** Same kind of three-app task (weather in Chrome, places in Maps, video on YouTube):
   - `gemini-flash-lite-latest`: stopped after Chrome (7 steps, ~57 s) and answered with places it never looked up, and no video.
   - `gemini-flash-latest`: did all three apps (~160 s) with real ratings, review counts and the video title.
   So **Flash is the default again**; Flash-Lite stays in the picker for short tasks.
2. **Rate limits ended runs after ~15 s of retries.** The Gemini client ignored the wait the server asks for. It now reads it, and a 429 is waited out for about two minutes.

**Changed:**
- Text-to-speech removed (natural voice, sherpa-onnx, spoken Live replies). APK back to 37 MB; the GPL question is gone.
- The working control is a floating bar at the bottom (mic with waveform, current step or what was heard, type, Stop). Nothing sits on the status bar, so notches and camera holes do not matter. The agent is told to ignore the bar in screenshots.
- Speech recognition is given the installed apps' names as expected words (Android 13+).

**Seen in the user's own Live sessions (chat history):** background talk and Hindi phrases were heard as tasks, and "stop listening" was heard as "shop listening".

**Next:**
- Live: ignore low-confidence and stray speech, and confirm before starting a task from idle.
- Cost: use Flash-Lite for short tasks and switch to Flash when a task spans apps (or check Flash-Lite's "done" with one Flash call).
- Old phones: the engine needs Android 11+. Supporting older versions means replacing APIs it relies on.

## Fifth round: free decision pilot, cost per step (Dec 19 2026)

**New free route found: Gemini Decision 2** (`POST /v1beta/decisions`, model `gemini-decision-2`). It answers typed questions (choice, score) over one shared input with zero output tokens. Free tier listed at 200 requests/min, 10,000/day; paid $0.10 per 1M input tokens. No tool calling, so it cannot run the agent alone. Same Gemini key.

**How it is used (the "pilot"):** before each main-model step, one request asks two questions at once: "which action next?" (tap element N / scroll down / back / other) and "state?" (working / loading / finished / blocked). When it is at least 80% sure, the app does that step without the main model. Everything still passes the risk checks and confirmation cards. It hands back after 3 steps in a row.

**Measured on the phone:**
| | tokens in | time | paid cost |
|---|---|---|---|
| Pilot request | 700-2,000 | 0.2-0.35 s | ~$0.00015 |
| Flash-Lite step | ~20,000 (18,000 cached) | ~1 s | ~$0.0012 |
| Flash step | ~18,500 (16,500 cached) | 2-3.5 s | ~$0.003 (about $0.014 when the cache misses) |

- Three-app task (weather in Chrome, restaurants in Maps, video on YouTube) on **Flash-Lite + pilot + finish check: all three apps, 146 s, 34 steps** (4 taken by the pilot). Before the finish check Flash-Lite quit after the first app. Miss: it gave restaurant names without the ratings asked for.
- The pilot is cautious: it acted on about 1 step in 8. Its sub-80% picks often differed from the main model's, so the threshold stays.

**Changed:** Flash-Lite is the Gemini default again (with the finish check); screenshots are sent only when the element list is thin ("Smart"); light models skip the per-step note; Live waits for "yes"/Start before starting an overheard task and ignores unclear or one-word speech.

**Other free routes checked (official pages, Dec 19 2026):** Groq and OpenRouter have small free tiers (tens to a hundred requests a day); Z.ai lists free GLM Flash models incl. a vision one (limits not stated); Cerebras is a paid trial; Mistral has no free API; GitHub Models was retired. On-device Gemini Nano is free but only on recent flagships and has no tool calling. Free Gemini usage is used by Google to improve its products.

**Next for cost:** let the pilot do more (per-app thresholds from logged agreement, a "type the obvious search" path), a lean tool list (the prompt + ~80 tool definitions are ~16,500 tokens of every step), and a second free provider as fallback when the daily limit is hit.

## Must-haves for the accessibility-tool review

- **Product:**
  - fully hands-free voice operation
  - works with TalkBack
  - speaks each step and result
  - large-button Easy Mode
  - starts from the Android accessibility shortcut
  - Stop at any time
  - confirms before sensitive actions
- **Declaration (Play Console):**
  - one core feature
  - disability types (Motor, Vision)
  - target users
  - a short video: open the app, enable the service, complete a task by voice
- **Consistent story everywhere:** store listing, website and screenshots all lead with hands-free access.
  If they market a general productivity bot to everyone, that contradicts the declaration.
- **Other Play items:**
  - privacy policy URL
  - Data Safety form: screen content and audio go to the user's chosen AI provider
  - "report this response" button (generative AI policy)
  - foreground-service declaration for the microphone
  - content rating
  - reviewer instructions with a test key
- **Permissions to drop from OpenPhoneUse for Play:** `ACCESS_BACKGROUND_LOCATION`, `USE_EXACT_ALARM` (alarm and
  calendar apps only), `READ_MEDIA_IMAGES` (use the photo picker), and `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`.
  Each needs its own Play justification. The agent can do these tasks through the phone's own apps instead.
- **Account:** a personal developer account must run a closed test with 12+ testers for 14 days before production.
  An organization account (D-U-N-S) skips this.

## Steps

1. **Run both on your phone.** Install JDK 21 and the Android 37 SDK platform. Build this fork and OpenPhoneUse from
   source and install both over USB. Try OpenPhoneUse with a free Gemini key. Pick the base.
2. **Make it ours.** Name, icon, package ID (permanent once on Play), MIT notices. Remove Skydive, the Codex login and WebRTC.
3. **Merge.** OpenPhoneUse engine and providers, plus Joyride's voice-first experience. On-device speech
   recognition and text-to-speech work with every provider.
4. **Accessibility features.** TalkBack pass, spoken feedback, Easy Mode, accessibility shortcut.
5. **Website (dothis.bot).** Landing page, privacy policy, terms, "get a free Gemini key" guide, Play badge.
6. **Play Console.** Accessibility-tool declaration and video, internal test, closed test (12 testers × 14 days), then production.
7. **If review pushes back:** fix what Google names and resubmit. Meanwhile, ship the full app as a direct APK
   from dothis.bot, and a Play version where the AI points and the user taps.

## Open questions

- App name and package ID?
- Play developer account: personal or organization?
- Test phone model and Android version?
- Keep the repo public and open source? This keeps us inside OpenAI's open-source plan-usage terms.
- Website: is it dothis.bot (`Jarvis-apps/dothis-site`)? Does the current DoThis feature stay?

## Later (v2)

- **Family hands (paid plan):** install the app on a parent's or relative's phone, then send tasks to it from your own
  phone ("book Mom a cab", "make her text bigger"). The other phone shows the eyes doing the task and approves each
  one. This plan includes our hosted AI, because the person being helped can't set up a key. Needs: phone pairing
  (QR code), a relay on our server, a permanent notice and per-task approval on the helped phone so Play doesn't read
  it as stalkerware. Decided Dec 22 2026: not in the first version.

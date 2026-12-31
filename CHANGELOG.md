# Changelog

All notable changes to OpenPhoneUse are listed here, newest first. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/). The Android package id is `bot.thee.dothis` (`com.phoneuse` up to 0.1.0).

## [1.1.3] - 2026-12-31

- The app no longer fetches or runs any code from the server. An earlier, unused self-update path downloaded a code bundle; downloading and running code next to the Accessibility service is exactly what phone protection flags as a harmful app, so it is gone. Nothing changes in how you set it up or what the app can do.

## [1.1.2] - 2026-12-31

- The download installs more quietly. The control features (Accessibility and notification access) are no longer switched on inside the downloaded file; the app turns them on itself the first time you open it, so fewer phones warn about the install. Nothing changes in how you set it up or what it can do.

## [1.1.1] - 2026-12-31

- When I ask you something and suggest an answer, the words "Reply…" no longer show through the suggested answer.

## [1.1.0] - 2026-12-30

- **A new first run.** A short demo shows one sentence turning into an alarm, a cab, a message and more. Then you pick a task and watch it happen on your own phone. The one switch Android needs is asked for only when that task needs it, with its steps drawn on the page and what I read and do said right above the button.
- **A new look everywhere**, in light and dark: one quiet sky behind every page, glass cards, a new font and a new **Tap and talk** button. It fits small phones, phones held sideways, foldables and tablets, and stands still where the phone's animations are off.
- **Voice**: I start listening sooner, follow the language you speak, and keep one microphone open while you talk. You can download **Clearer voice** for your language: speech is then turned into text on your phone and sent to no speech service.
- I use the phone more carefully: the cursor goes along with every scroll, small buttons and buttons without a label are found, and a step that did nothing is no longer taken for done. A task that repeats itself stops instead of going on and on.
- An answer can show a picture of the result.
- Under an answer you can say whether I got it right. What went wrong is read before the next task like it.
- After the last free task its answer says so, with how to go on. The plans open when you ask for the next task, and never while you are in another app.

## [1.0.2] - 2026-12-30

- You can now download DoThis bot straight from [dothis.bot](https://dothis.bot). It installs with the Accessibility switch off, so phones that block downloaded apps let it through; the first time you open it, it sets itself up and then asks for the switch.
- The first run no longer asks for Accessibility, and the app no longer asks to send notifications after the first task. Accessibility is asked for when something you tap needs it, and notifications can be turned on in **Settings**.

## [1.0.1] - 2026-12-25

- The app no longer tells Android that it is an "accessibility tool", a label kept for apps made only to help people with disabilities. DoThis bot is for everyone. It works as before, except that it may not see screens which an app shows to such tools alone.
- Before Android's notification access opens, the app now says what it reads, how long it keeps it and where it goes, and asks for your yes, wherever you came from.
- The question before Accessibility says more exactly when the screen is read, and when a message can go out without asking.

## [1.0.0] - 2026-12-25

- The app has a home on the web: [dothis.bot](https://dothis.bot), with the newest version to download, the privacy page and the terms. A task you share is now a link that opens in the app.
- **60 tasks, paid once** (web shop): a pack of tasks on our AI with no key to set up, no subscription and no end date. Where it is sold, it is what the plans open with when the free tasks are used up. The code on its receipt brings what is left to another phone. It is not a plan: shortcuts and routines stay as they were.
- When the tasks on our AI are used up and you have saved a Google key of your own, the app goes on with that key by itself instead of asking you to get one.
- Plans: closing them while the payment page is still opening stops it. Buying Plus while Pro still runs leaves Pro on to its end, and the page says what becomes of the plan you have. A payment that clears later starts its plan the next time the app is in front. If a renewal failed, that is what you see first. A plan bought on the web can be brought back with its code in the copy from Google Play too.
- If Android no longer lets the app ask for the microphone, tapping **Live** says so and opens the right settings page. Before, nothing happened.
- The screen may turn off again when a question has waited a few minutes, or when the phone is handed to you.
- The privacy page says more exactly what goes where, and the question about counting names Google Analytics.
- Arabic: page turns, bars and the usage dates run the right way, and Live speaks Arabic throughout.
- A new home: one question, three tasks that start with a tap, and one big **Live** button at the bottom that is easy to reach.
- A new first run: see one real task done on your own phone first, then get your own free Gemini key with the app's help, then start.
- Looking at another AI in **Settings › Your AI** changes nothing. The one you use stays until you save a key, sign in or tap **Use**. Before, a tap on another tab switched at once, and Pro or the free tasks stopped working.
- Notification text goes to your AI only when you ask about your notifications. Sorting them into replies, money and parcels in the background is now off until you turn it on; the app asks once. Before, it was on from the start, while the app said otherwise.
- The assistant sheet no longer sends the screen's text when it opens. **Ideas for this screen** is offered there, and a tap sends it. If you pick it yourself under **Press and hold side button**, the ideas come by themselves as before.
- Whoever bought Plus **once, for good** is no longer offered Plus by the month or the year. Pro is still there to take.
- A task that just worked can be kept, right under its answer: **Do this every day** opens the routine builder with the task filled in, and **Save as a shortcut** keeps it to be done in one go (shown when the run saved a route). The first routine that works the phone is now free; more come with Plus.
- Nobody is asked for a key while a free task is left: after the first task the app goes to the home with "2 free tasks left: ask me anything". The key comes when the free tasks are gone, in words for someone who has never heard of one.
- The three first tasks are problems everyone has, all inside Android's own settings: why the phone is slow, why the battery drains, and which apps send the most notifications (it asks before it silences any).
- A payment or banking app that won't open while the bot is on: the first time one comes to the front, a notification offers **Switch me off**, and the same is under Settings > Phone permissions. The app's own page switches it on again.
- The way past Android's "Restricted setting" opens by itself for whoever comes back from Settings with the switch still off.
- The plans open on the monthly price, not the yearly one.
- Three free tasks work with nothing to set up, also for someone who skips the first run. When they are used up, the chat offers **Get my free key** right there.
- A usage bar on the home, in Settings and in Usage shows how much is used and moves after every task.
- Settings is one short page. **Your AI** and **More settings** hold the rest, and **Privacy** shows what the app reads, what it sends and what stays on the phone, with your install ID.
- **Stop** is always on the screen while the bot works in another app: one word on a red button that also works for a shaking finger. The power button stops it too, and with Live on, so does saying "stop" in many languages. Hold the side button during a task and the assistant opens on a big **Stop**; what you say or type there goes to the task.
- Touch the phone while the bot works and it waits for you, then looks at the screen again before it goes on. Say "wait" for a longer pause and "carry on" when you are ready. Before, it could still tap where it had meant to on the screen you had just left.
- Every question and approval has **Stop** under it, and an approval has **Change it**: say or type what should be different ("to Anna instead") and nothing is sent until the new version is shown. With Live on, "no" always declines.
- Before any message goes out you see who gets it and every word of it, once, and it goes out only after your yes: a tap, or "yes" with Live on. The name is read off the screen, so you also notice when the wrong chat is open. Another text or another chat asks again. This now also holds for messages you dictated word for word. A routine's own saved message and **Full Access** work as before.
- Only you give the orders. Whatever a page, message, mail or notification tells the bot to do, it treats as something it read: it goes on with your task and tells you what was asked. It is told not to pass on a one-time code it comes across, and it leaves a page it recognises as a scam even when it believes you wanted to go there.
- Payments, messages, deletions and passwords are recognised in many more languages and payment and bank apps, also by a price in rupees, so your yes comes first there too. A one-time code goes into its field only if you gave it to the bot yourself.
- Sounds know their place. The typing sound is softer and only marks the start of a line, and it stays silent with silent mode, Do Not Disturb, a call, music, or when the phone's own touch sounds are off. **Read answers aloud** keeps quiet on silent or vibrate too unless you wear wired headphones or a hearing aid, turns music down while it reads, and stops for a call. With it on, questions and approvals are read out as well. With Live on, you are heard while the cursor types.
- With Live on, the microphone closes while the phone is locked and during a call, so nobody near a phone on a table can give it something to do.
- Each step is said in plain words, with the app's own name ("Opening Settings"). A task you stopped says so and no longer offers to be shared.
- New icons, one soft family everywhere: solid rounded shapes for what you press, matching round lines for small signs. The widgets and notifications use the same ones.
- New motion throughout, and far less work while nothing moves: the glow, the cursor and the button only draw when something changes.
- The app counts which steps people get to, such as "first task done", with Google Analytics, so we can see where they get stuck. Never the screen, the words or the apps used, no advertising ID, and one switch in **Settings › Privacy** turns it off. In the European Economic Area, the United Kingdom and Switzerland it asks first. Only builds made with the owner's Analytics key count: a debug build, or one you make yourself, doesn't.
- If the app stopped by accident, the next start offers to send a short report by email. It holds the phone's model and the place in the code, never your chats or your screen, and you see it before it goes.
- DoThis bot has its own app ID, `bot.thee.dothis`, so it installs beside an earlier test version and starts fresh. Remove the old one when you no longer need its chats.
- The app you install asks for fewer permissions: all files, photos, the location while the app is closed and running in the background without limits are gone. Tasks with files and photos go through the Files and Photos apps instead. Routines for a place, or for one Wi-Fi by its name, need the developer build.
- Reminders and timed routines ask for **Alarms & reminders** when the phone doesn't allow it yet, so they come right on time.

- OpenCode Go and Zen work as an **Other (OpenAI-compatible)** server. A chat request now carries the per-conversation `x-opencode-session` header those gateways require, so it answers instead of failing with `400 MissingSessionID`.
- Tap the search summary under an answer to see the queries and cited pages. Searches with the same queries share a heading. Pages already listed on a results card stay on the card. When there are no other citations, the summary shows just the search count and opens the queries if available. When the sheet lists pages, the source count includes all distinct citations in the answer. Pages without a matching search appear under "Sources cited". (#36)
- Source links on results cards now open even when the address starts with uppercase `HTTPS://`. A link without a title shows its site name.
- Choose which tiles appear on Today and where they sit. Hold and drag a tile to move it, or drag a corner to resize it. Other tiles shift to make room. In the editor, TalkBack move actions and Alt + arrow keys can swap tiles even on a full board. Today remembers your layout between launches. (#47)
- Tap an action in a live or saved chat to see what the phone did. When OpenPhoneUse couldn't confirm the outcome it says so, and the assistant's own sentence about the following screen can appear below, marked "The assistant saw:". Link steps can name the intended action in plain language and show the destination's host. Volume steps name the control and show the level the phone reported. Each plan update appears where it happened among the steps. Expand it to see the checklist recorded at that point. (#36)
- In an answer that used web search, a source reference the model put in the middle of a line, for example between two sentences, no longer leaves a double space.
- Routes: a task that worked is saved as a route the next run can replay in one step, so a request done before (for example searching an app for articles about something) skips most model calls. Each step is found by its label on screen, and what you typed is kept as a blank to fill, never saved. A replay that gets stuck hands over to the agent, which finishes the task and learns the way again; a route that fails twice in a row is dropped. Routes are kept with the app tips, under the same memory switch, and never include steps that pay, send, delete or change settings.
- A route is no longer saved, or replayed, when two buttons on the screen differ only in spacing or capitals (for example "Ann A" and "Anna"). Before, the replay could tap the wrong one and report it as done. (#63)
- Routines with a time window no longer disappear after the phone's language changes to one with its own digits, such as Arabic. The time is now saved in plain digits, and routines saved the old way are read again. (#62)

- The agent no longer goes round in circles. When the same step on the same screen leads back to the same screen, the next result says so, and a third try is not run: the agent has to do something different, ask you, or stop. For example, tapping the home screen's page indicator back and forth while tidying folders.
- A tap the app reports as done but that changes nothing is touched once more for real, and a step that leaves the screen exactly as it was says "no visible change", so the agent stops repeating it. A step that only changes a number, like a quantity going up, counts as a change.
- The agent opens an app fresh only the first time in a task, checks results on the screen it is on instead of leaving and reopening, and asks when the screen cannot show which item you meant.

- The default model is GPT-6.2 Sol, in place of GPT-6.1 Terra, for the ChatGPT plan and an OpenAI API key. A model you picked yourself stays as it is; with **Auto**, the app moves to GPT-6.2 Sol.

- More AI providers under **Other (OpenAI-compatible)**: Cerebras, Fireworks, Kimi, Z.ai (GLM), Qwen, MiniMax, Hugging Face, NVIDIA, SambaNova, DeepInfra, Nebius, SiliconFlow, Cohere, Upstage and CLOVA Studio online, and vLLM, llama.cpp and Jan on the phone. Settings shows online services and servers on the phone as two groups.
- A server that refuses the usage request in the stream (CLOVA Studio, SambaNova) is asked again without it instead of failing.
- With Kimi, MiniMax and DeepSeek's thinking models, the model's reasoning goes back with its tool calls, which those servers require to continue a task.
- The send confirmation shows the whole message with its line breaks. Before, it cut the text after 60 characters, so a long message could not be checked before it went out. A message over 4,000 characters says how much more there is. (#39)
- The panel shown while the agent works can be folded to one line with the status and **Stop** (the arrow next to Stop), so the app underneath stays visible, in landscape above all. Tap the line to open it again. A confirmation or a question opens it by itself. (#18)
- Two benchmark tasks: setting a 5-minute timer (`set_timer`) and putting the media volume at half (`set_volume`). The graded suite now has 33 tasks. (#7, #8)
- With Ollama, a model that does not support thinking now answers instead of failing: the request is sent again without the reasoning setting. (#48)

## [0.0.10] - 2026-12-03

- The in-app microphone waits 6 seconds for your first word and through a pause, instead of stopping after a second or two. What you say before and after a pause becomes one message. Choose 3, 6 or 10 seconds under **Settings → Display and voice → Dictation wait time**. **Done** and **Cancel** end the wait at once. Where your words are sent without a tap (the voice sheet for the assistant, the tabletop voice button), the wait covers only the time before your first word, and the request goes out as soon as it did before. One tap keeps the microphone open for a minute at most. (#25)
- The microphone closes when the screen turns off while the voice sheet is listening, and when you leave the tabletop voice button while it is listening. Before, it stayed open until the speech service stopped by itself. (#25)

## [0.0.9] - 2026-12-02

- When Gemini, Grok or an OpenAI-compatible server refuses the API key, the message adds the server's own reason and the HTTP status, and says when no key was sent at all. The key is masked out of the reason. (#45)
- The default assistant shows its input and microphone as soon as the sheet opens. With “Talk right away” selected, the sheet listens at once when the phone is unlocked, microphone permission is granted and an in-app recognizer is available. Tap the text field to switch to typing; words already heard stay in the field. Turning the screen off stops the listening and keeps them the same way. “Ideas for this screen” stays the default. (#37)
- The microphone in the chat box works again after you have used the assistant's voice sheet. Before, it showed "No connection for voice input" on every tap until you sent a message or restarted the app. (#42)
- ChatGPT sign-in no longer fails when the phone blocks the app's network while the browser is in front. The app keeps trying for about 90 seconds, so returning to it finishes the sign-in. A network error now names its kind, and the browser page says to go back to the app. (#34)
- In a batch, the step right after a two-finger rotation or swipe checks screen capture again even when the screen looks unchanged, and a two-finger gesture makes one capture check before it starts instead of two.

## [0.0.8] - 2026-11-23

- Dictation in the floating panel fills its input so you can edit a follow-up before pressing Send. When the task ends, the chat keeps any unsent words from the panel. (#24, #23)
- Photos and files finish importing into the conversation where you attached them, even if you switch chats. (#24)
- The agent can adjust its finger spacing to rotate small objects, or swipe two fingers side by side to pan a canvas or tilt a 3D map. (#27, #26)
- When Android reports a failed display capture check, the agent withholds the screen and stops actions aimed at it, including in text-only mode and during a batch. A temporary failure prompts a fresh screen read. A failed retry on the same app produces a protection notice. (#31)
- **Enter a PIN during handoff.** A compact bar shows what the agent needs you to do and leaves room for the app’s keypad. Tap the instructions to read more, **Move** to uncover a control, or **Done, continue** when you finish. (#33, #32)
- **The app speaks English on phones not set to Korean.** Cards, routine messages, notification summaries, parcel and payment lines, permission notes, errors and the instructions sent to the model follow the app language. Before, many of them stayed in Korean. (#19, #20, #21, #22)
- **Voice input follows the device language by default.** Before, it always listened for Korean, so speech in other languages came out as Korean text. You can still pick a language under **Speak by voice**. (#35)
- **Notifications are understood by the model.** Payments, parcels and replies are read from notification text by your model instead of fixed patterns, which works across apps and languages and checks amounts against the original text. It runs in the background and is on by default. A first-run notice explains it, and **Analyze notification content** in Settings turns it off. Requests appear in Usage as Notification analysis.
- The routine card keeps the place line and map inside their space, the trash card no longer crashes on a very large count, and the notification digest uses the singular for one item.

## [0.0.7] - 2026-11-15

- **Any OpenAI-compatible server.** A new "Other" provider takes a base URL and an API key. Presets fill in OpenRouter, Groq, Mistral, Together, DeepSeek, Ollama and LM Studio, or you can enter any server that speaks Chat Completions, then pick a model from the list it offers. A local server may need no key. The model must support tool calling. Plain http works only for a server on the phone itself; anything else needs https.
- **Routines follow the app language.** The message a routine sends when it starts on its own used Korean for its fixed lines, so an English phone saw Korean at the start and end of the routine's conversation. Those lines now follow the app language.
- **Choose how soon a routine may run again.** Routines that start on a place, a notification, a device or a calendar event have a "Run again after" choice: every time, 5 minutes, 15 minutes, 1 hour or once a day. Before, it was always one hour. Running a routine by hand with "Run now" no longer starts the wait. A routine that starts on a notification or a device and calls the model still waits at least 5 minutes, so a busy app cannot start runs back to back.

## [0.0.6] - 2026-11-13

- **No texts, calls, call log or contacts permissions.** Galaxy phones refused to install the app as a suspected phishing app ("악성 앱으로 의심"), and those permissions next to accessibility are what phishing apps ask for. The APK now leaves them out. Calls, texts and contacts go through the phone's own Phone, Messages and Contacts apps on screen, and the `call`, `send_sms`, `sms_search`, `find_contact`, `recent_calls` and `add_contact` tools are offered only in a build that declares those permissions.

## [0.0.5] - 2026-11-13

- **An even smaller download.** The APK is about 6 MB. R8 now also shrinks the Anthropic SDK, using the rules the SDK ships for it; Claude requests, streamed replies, thinking and tool calls were checked on a shrunk build.

## [0.0.4] - 2026-11-12

- **A smaller download.** The APK is about 13 MB instead of 75 MB. Release builds are now shrunk with R8 and their code is stored compressed. Nothing changes in what the app does.

## [0.0.3] - 2026-11-11

- **The default model follows new releases.** The model sheet has an "Auto · always the newest" choice at the top. While it is on, the default moves to the highest-numbered model of the same family in your provider's own list (for example GPT-6.1 Terra to GPT-6.2 Terra), and the lighter model used for routine steps follows the same way. Tiers, previews and dated snapshots never replace one another. Picking a model by hand keeps it until you choose Auto again. With an OpenAI key, the list now shows only chat models.
- **Updated libraries.** Jetpack Compose, the Android Gradle Plugin 9.5, Kotlin 2.4.21, OkHttp 5 and the Anthropic SDK 3.6 are updated, and the app now compiles against Android 37. It still targets Android 36, so nothing changes in how it behaves on your phone.

## [0.0.2] - 2026-11-11

- **A calmer look.** The side-button sheet rises from the bottom with a plain shadow instead of a blue glow, shows three suggestions for the screen, and has one button that is the mic while the box is empty and send once you type. "Continue" is a text toggle at the top. The six home-screen widgets are redrawn, and the widget list now shows what each one looks like. Accents are down to one orange: the blue edge glow, purple memory and security cards, amber payment cards and green checks are gone. The other screens are unchanged.
- **The basics, done directly.** Calls, texts, alarms and timers no longer go through the screen. A new `call` tool calls a number or a contact by name. `send_sms` takes a name too and no longer shows a draft card before its confirmation. `set_alarm` takes repeat days, and a new `set_timer` starts a countdown. Each has its own confirmation card; a call, alarm or timer you asked for in your own message goes ahead without it, and so does a contact whose name and number you typed yourself. More direct tools: `flashlight`, `set_volume` (with ringer mode), `media_control`, `device_status`, `recent_calls` and `add_contact`. The app asks for the phone-call, call-log and write-contacts permissions when these are first used, and silent mode needs Do Not Disturb access. An alarm or timer the app could not check afterwards is reported as requested, not as set.
- **Tidying a large folder.** A new `move_files` tool moves every file matching a name pattern in one call, `list_dir` pages through long folders and counts what they hold by type, and the agent now sorts a folder by kind instead of asking for a scope. Before, a Download folder with hundreds of files ended in "please narrow it down". File steps also show plain words instead of tool names.
- **Back to the chat after a task.** A run that worked inside another app now returns to the chat when it ends, unless media is playing or a call is active. Before, a finished game, a filled form or a photo could leave you in that app.
- **What leaves the phone, stated correctly.** The READMEs and landing page now list what a task can send to the model provider and to OpenStreetMap, and the routine map credits OpenStreetMap.
- **Open-source licences in the app.** Settings → About lists every bundled library and its licence, generated at build time. The sign-in notice now says routines can use your plan in the background. The install notes explain the Google Play Protect warnings.

## [0.0.1] - 2026-11-04

First release.

- **Operates the phone like a person.** The agent reads each screen through Android's accessibility service, as an element list and a numbered screenshot, then taps, types, scrolls and moves between apps. It runs on the phone, with no PC, ADB or root.
- **Your choice of model.** Sign in with a ChatGPT plan, or use an OpenAI, Claude, Grok or Gemini API key. GPT-6.1 Terra with fast mode is the default.
- **Asks before it matters.** Money and security actions always ask first, and bulk or permanent deletes do too. The model never types passwords, and keys stay in the Android Keystore.
- **A full chat app.** Memory, web search with sources, voice input, routines, a Today brief, home-screen widgets and notifications that can act.
- **Plan limits handled honestly.** A ChatGPT plan sign-in reports no usage data, so the app links to "Manage usage" in ChatGPT settings. After a usage limit, automatic requests stop for an hour while what you type still goes through.
- **Benchmark suite** in `bench/`, with graded rubrics, blind judge packets and a score report.

Anyone with an earlier test build must uninstall it first: those were signed with a different key and carry a higher version code.

[0.0.3]: https://github.com/joungminsung/openphoneuse/releases/tag/v0.0.3
[0.0.2]: https://github.com/joungminsung/openphoneuse/releases/tag/v0.0.2
[0.0.1]: https://github.com/joungminsung/openphoneuse/releases/tag/v0.0.1

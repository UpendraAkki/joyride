"""Walks through the app on an emulator like a new person would, against the stand-in server (fake_ai.py), and leaves
pictures, videos and numbers in a folder:

    python3 bench/screens/walk.py app-demo.apk out [first|work|looks|buy]

The parts need nothing from each other, so each can have an emulator of its own.
Never `uiautomator dump` while a task runs: it switches our accessibility service off for a moment and ends the task.
So a running task is only photographed, and its end is read from the stand-in's log.
"""
import json
import pathlib
import re
import statistics
import subprocess
import sys
import time
import traceback
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET

APP = "bot.thee.dothis"
SERVICE = f"{APP}/com.phoneuse.service.PhoneUseAccessibilityService"
APK = sys.argv[1]
OUT = pathlib.Path(sys.argv[2] if len(sys.argv) > 2 else "out")
PART = sys.argv[3] if len(sys.argv) > 3 else None
OUT.mkdir(parents=True, exist_ok=True)
problems = []
numbers = {}
shots = 0


def adb(*args, timeout=60, binary=False):
    out = subprocess.run(["adb", *args], capture_output=True, timeout=timeout).stdout
    return out if binary else out.decode("utf-8", "replace").strip()


def sh(command, timeout=60):
    return adb("shell", command, timeout=timeout)


def say(text):
    print(time.strftime("%H:%M:%S"), text, flush=True)


def problem(text):
    problems.append(text)
    say("PROBLEM " + text)


def shot(name):
    global shots
    shots += 1
    (OUT / f"{shots:02d}-{name}.png").write_bytes(adb("exec-out", "screencap", "-p", binary=True))


def nodes():
    """What is on screen: (words, (left, top, right, bottom), clickable)."""
    for _ in range(4):
        raw = adb("exec-out", "uiautomator", "dump", "/dev/tty", timeout=40)
        start, end = raw.find("<?xml"), raw.rfind("</hierarchy>")
        if start >= 0 and end > 0:
            found = []
            for n in ET.fromstring(raw[start:end + 12]).iter("node"):
                box = tuple(map(int, re.findall(r"-?\d+", n.get("bounds"))))
                words = " | ".join(w for w in (n.get("text"), n.get("content-desc")) if w)
                found.append((words, box, n.get("clickable") == "true"))
            return found
        time.sleep(1)
    return []


def find(words, wait=10):
    """The centre of what says [words] (its start, any case), or None."""
    until = time.time() + wait
    while True:
        seen = nodes()
        for exact in (True, False):
            for text, (l, t, r, b), _ in seen:
                parts = [p.strip().lower() for p in text.split(" | ")]
                if any(p == words.lower() if exact else p.startswith(words.lower()) for p in parts) and r > l and b > t:
                    return (l + r) // 2, (t + b) // 2
        if time.time() > until:
            return None
        time.sleep(0.5)


def window(title):
    """Where one of the app's windows over other apps is, read without disturbing the running task, or None."""
    for part in sh("dumpsys window windows").split("Window #")[1:]:
        if title in part.split("\n", 1)[0]:
            box = re.search(r"\bframe=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", part)
            return tuple(map(int, box.groups())) if box else None
    return None


def colour(red, green, blue):
    """The middle of what is drawn in exactly this colour, or None: for buttons on a screen that can't be read."""
    raw = adb("exec-out", "screencap", binary=True)
    width, height = int.from_bytes(raw[:4], "little"), int.from_bytes(raw[4:8], "little")
    pixels, wanted = raw[len(raw) - width * height * 4:], bytes((red, green, blue, 255))
    found, at = [], pixels.find(wanted)
    while at >= 0:
        if at % 4 == 0:
            found.append(divmod(at // 4, width))
        at = pixels.find(wanted, at + 1)
    if len(found) < 40:
        return None
    return statistics.median_low([x for _, x in found]), statistics.median_low([y for y, _ in found])


def touch(x, y):
    sh(f"input tap {x} {y}")


def tap(words, wait=10):
    at = find(words, wait)
    if at is None:
        problem(f"'{words}' is not on the screen")
        shot("missing")
        return False
    touch(*at)
    return True


def scroll_to(words, pages=6):
    """Brings [words] into view and gives their place, or None."""
    for _ in range(pages):
        at = find(words, 0)
        if at and at[1] < 1450:
            return at
        sh("input swipe 360 1200 360 500 400")
        time.sleep(0.9)
    return find(words, 1)


def server_log():
    return json.load(urllib.request.urlopen("http://127.0.0.1:8787/log"))


def count(kind):
    return sum(1 for entry in server_log() if entry[1] == kind)


def wait_for(kind, more_than, seconds):
    until = time.time() + seconds
    while time.time() < until:
        if count(kind) > more_than:
            return True
        time.sleep(0.3)
    return False


def record(name, seconds):
    """Films the screen in the background; call the result to stop waiting and fetch the video."""
    film = subprocess.Popen(["adb", "shell", f"screenrecord --bit-rate 6000000 --time-limit {seconds} /sdcard/{name}.mp4"])

    def fetch():
        film.wait(timeout=seconds + 30)
        time.sleep(1)
        adb("pull", f"/sdcard/{name}.mp4", str(OUT / f"{name}.mp4"))
    return fetch


def frames():
    found = re.search(r"Total frames rendered: (\d+)", sh(f"dumpsys gfxinfo {APP}"))
    return int(found.group(1)) if found else 0


def cpu():
    """Processor time the app has used so far, in ms."""
    pid = sh(f"pidof {APP}").split()
    if not pid:
        return 0
    stat = sh(f"cat /proc/{pid[0]}/stat").rsplit(")", 1)[-1].split()
    return (int(stat[11]) + int(stat[12])) * 10


def cost(name, seconds=10):
    """What the app draws and computes while nobody touches the phone."""
    f, c = frames(), cpu()
    time.sleep(seconds)
    f2, c2 = frames(), cpu()
    numbers[name] = {"frames_per_second": round((f2 - f) / seconds, 1), "cpu_percent_of_one_core": round((c2 - c) / seconds / 10, 1)}
    say(f"{name}: {numbers[name]}")


def service_on():
    sh(f"settings put secure enabled_accessibility_services {SERVICE}")
    sh("settings put secure accessibility_enabled 1")


def open_app():
    sh(f"am start -W -n {APP}/com.phoneuse.ui.MainActivity")


def scene(run):
    say("--- " + run.__name__)
    try:
        run()
    except Exception as e:
        traceback.print_exc()
        problem(f"{run.__name__}: {type(e).__name__}: {e}")
        try:
            shot("stopped")
        except Exception:
            pass


def install():
    say(adb("install", "-r", APK, timeout=240))
    sh("settings put global hide_error_dialogs 1")
    sh("settings put secure immersive_mode_confirmations confirmed")
    sh("svc power stayon true")
    # Steps are counted as a test, and Google's library writes each one in the log.
    sh(f"setprop debug.firebase.analytics.app {APP}")
    sh("setprop log.tag.FA VERBOSE")
    sh("setprop log.tag.FA-SVC VERBOSE")
    adb("logcat", "-G", "16M")
    adb("logcat", "-c")
    if PART == "work":
        sh(f"pm grant {APP} android.permission.POST_NOTIFICATIONS")


OWN_FACTS = {"via", "ai", "task", "plan", "why", "hands", "seconds", "steps", "screen_name", "screen_class"}


def counted():
    """What the app has counted so far, from the log of Google's library: (step, {fact: value})."""
    log = adb("logcat", "-d", "-v", "raw", "-s", "FA:V", "FA-SVC:V", timeout=60)
    found = []
    for name, facts in re.findall(r"^Logging event[^\n]*?name=([a-zA-Z_]+)[^\n]*?params=Bundle\[\{(.*?)\}\]", log, re.M):
        pairs = (p.split("=", 1) for p in facts.split(", ") if "=" in p)
        found.append((name, {re.sub(r"\(.*\)", "", k): v for k, v in pairs}))
    return found


def counting(*expected):
    """The steps this part went through were counted, and nothing but our own words and numbers went with them."""
    time.sleep(3)
    if "Cannot log screen view" in adb("logcat", "-d", "-v", "raw", "-s", "FA:W", timeout=60):
        problem("a screen was not counted: Google's library takes the app to be in the background")
    seen = counted()
    (OUT / "counted.txt").write_text("\n".join(f"{n} {f}" for n, f in seen), encoding="utf-8")
    (OUT / "counting.txt").write_text(adb("logcat", "-d", "-v", "time", "-s", "FA:V", "FA-SVC:V", timeout=60), encoding="utf-8")
    names = {name for name, _ in seen}
    missing = [e for e in expected if e not in names]
    if missing:
        problem("not counted: " + ", ".join(missing))
    for name, facts in seen:
        for key, value in facts.items():
            if key in OWN_FACTS and not re.fullmatch(r"[a-z_]+|\d+", value):
                problem(f"{name} carries a text: {key}={value}")
            if key in ("firebase_error", "_err", "error"):
                problem(f"{name} is not a name Google takes")


def past_the_demo(wait=25):
    """Skips the short demo and goes on to the first task."""
    if not tap("Skip", wait):
        return False
    time.sleep(2)
    if not tap("Get started"):
        return False
    time.sleep(2)
    return True


def quick_start():
    """Past the first run without its task, like someone in a hurry: the free tasks must still work afterwards."""
    open_app()
    if not past_the_demo():
        return
    service_on()
    tap("Look around first", 20)
    time.sleep(2)
    if find("You're all set", 5):  # With nothing free left the key's page comes first.
        tap("Look around first")
    else:
        tap("Maybe later", 3)
        time.sleep(2)
        tap("Look around first")
    time.sleep(2)
    shot("home-after-skipping")


def first_run():
    fetch = record("hello", 40)
    time.sleep(1.2)
    open_app()
    for i in range(18):
        shot(f"hello-{i:02d}")
        time.sleep(1.2)
    fetch()
    if not find("Get started", 20):
        return problem("the demo doesn't end at its button")
    shot("hello-end")
    cost("the demo's last page")
    if not tap("Get started"):
        return
    time.sleep(1.5)
    shot("pick")
    sh("input keyevent BACK")  # Leaves the app: the demo must not come a second time.
    time.sleep(1)
    sh(f"am force-stop {APP}")
    open_app()
    time.sleep(2)
    if find("Skip", 2) or find("Get started", 1):
        problem("the demo came a second time")
    if find("Agree and open Settings", 2):
        problem("the first run asks for control before anything needs it")
    # A task needs control: only then is it asked for.
    if not tap("Why is my phone slow?", 15):
        return problem("the first task is not offered")
    for i in range(5):
        shot(f"control-{i}")
        time.sleep(1.2)
    # Once back from Android's settings without having switched it on, there is help for when Android blocks it.
    if tap("Agree and open Settings"):
        time.sleep(3)
        shot("android-settings")
        open_app()
        time.sleep(1.5)
        shot("control-again")
        if tap("Greyed out", 5):
            time.sleep(1)
            shot("control-help")
    # Closed before control comes on, or the task would start by itself: first_task starts it.
    sh("input keyevent BACK")
    time.sleep(1.5)
    service_on()
    time.sleep(3)
    shot("pick-a-task")


def first_task():
    done = count("finished")
    at = find("Why is my phone slow?", 15)
    if at is None:
        return problem("the first task is not offered")
    time.sleep(4)  # The service comes back after the look at the screen.
    fetch = record("task", 45)
    time.sleep(1)
    touch(*at)
    for i in range(12):
        time.sleep(1.4)
        shot(f"task-{i:02d}")
    if not wait_for("finished", done, 45):
        problem("the first task did not finish")
    for i in range(4):
        time.sleep(2)
        shot(f"task-end-{i}")
    fetch()
    if not find("Next", 15):
        return problem("no way on after the first task")
    shot("it-worked")


def all_set():
    """After the first task nobody is asked for a key: two free tasks are left, and the home comes next."""
    tap("Next")
    time.sleep(2.5)
    if find("Get my free key", 2):
        problem("a key is asked for while free tasks are left")
    if not find("2 free tasks left: ask me anything.", 5):
        problem("the last page doesn't say what is still free")
    shot("all-set")
    cost("all-set page")
    tap("Look around first")
    time.sleep(2)


def home():
    shot("home")
    time.sleep(12)  # The face breathes twice after it appears; what counts is what the home costs afterwards.
    cost("home, nobody touching")
    sh("cmd uimode night yes")
    time.sleep(3)
    shot("home-dark")
    time.sleep(10)
    cost("home in the dark, nobody touching", 5)
    sh("cmd uimode night no")
    time.sleep(2)
    if tap("Menu and chats"):
        time.sleep(1.5)
        shot("drawer")
        used = find("1 of 3", 3) or find("2 of 3", 2)
        if used:
            touch(*used)
            time.sleep(1.5)
            shot("usage")
            sh("input keyevent BACK")
        sh("input keyevent BACK")
        time.sleep(1)
    counting(
        "setup_hello", "control_asked", "control_agreed", "control_help", "control_on", "setup_task",
        "task_started", "task_done", "first_task_done", "setup_all_set",
        "setup_left", "screen_view",
    )


def settings_pages():
    if not tap("Menu and chats") or not tap("Settings"):
        return
    time.sleep(1.5)
    for i in range(3):
        shot(f"settings-{i}")
        sh("input swipe 360 1250 360 350 500")
        time.sleep(1)
    for name, row in (("more", "More settings"), ("privacy", "Privacy"), ("permissions", "Phone permissions"), ("your-ai", "Use ChatGPT, Claude or another AI")):
        at = scroll_to(row) if name in ("more", "privacy") else None
        if at is None:
            for _ in range(4):
                sh("input swipe 360 500 360 1400 200")
            time.sleep(0.8)
            at = scroll_to(row)
        if at is None:
            problem(f"Settings has no '{row}'")
            continue
        touch(*at)
        time.sleep(1.8)
        for i in range(2):
            shot(f"settings-{name}-{i}")
            sh("input swipe 360 1250 360 350 500")
            time.sleep(1)
        if name == "privacy":
            for _ in range(8):
                sh("input swipe 360 1300 360 250 150")
            time.sleep(1)
            shot("settings-privacy-end")
        sh("input keyevent BACK")
        time.sleep(1.5)
    sh("input keyevent BACK")
    time.sleep(1)


def used_up():
    """The fourth free task: the chat says so and offers the person's own key right there."""
    new_chat()
    before = count("used up")
    fetch = ask("check my battery", "used-up", 14)
    if fetch is None:
        return
    if not wait_for("used up", before, 15):
        problem("a fourth free task was not refused")
    fetch()
    open_app()
    time.sleep(2)
    shot("used-up")
    if tap("Get my free key", 8):
        time.sleep(2)
        shot("used-up-key")
        if tap("I have a key", 5):
            time.sleep(1.5)
            shot("used-up-key-own")
            tap("Get one for me instead", 5)
            time.sleep(1)


def ask(words, name, seconds):
    """Types a task on the home and films it; the pictures come as it works."""
    open_app()
    box = find("Or type it here", 8) or find("Message or task", 4) or find("You can type", 3)
    if box is None:
        problem("no box to type in")
        return None
    touch(*box)
    time.sleep(1.2)
    sh("input text '" + words.replace(" ", "%s") + "'")
    time.sleep(0.8)
    send = find("Send", 5)
    shot(f"{name}-typed")
    if send is None:
        problem("no Send button")
        return None
    time.sleep(4)
    fetch = record(name, seconds)
    time.sleep(1)
    touch(*send)
    return fetch


def new_chat():
    open_app()
    at = find("New chat", 3)
    if at:
        touch(*at)
        time.sleep(1.5)


def thinking():
    """The bot over another app while the AI takes its time: this must cost next to nothing."""
    new_chat()
    fetch = ask("think long about updates", "thinking", 22)
    if fetch is None:
        return
    wait_for("call", count("call"), 15)
    time.sleep(7)
    shot("thinking")
    cost("over another app, thinking", 6)
    fetch()
    time.sleep(6)
    shot("thinking-end")
    if find("Message or task", 1):
        sh("input keyevent BACK")
        time.sleep(1)
    shot("feedback-asked")
    if tap("No, something went wrong", 5):
        time.sleep(1.2)
        tap("Kept repeating", 3)
        time.sleep(0.8)
        shot("feedback-card")
        tap("Cancel", 3)


def question():
    new_chat()
    done = count("finished")
    fetch = ask("which one should I text", "question", 20)
    if fetch is None:
        return
    time.sleep(6)
    shot("question")
    fetch()
    if tap("Sam Lee", 8) and not wait_for("finished", done, 20):
        problem("the answer did not reach the AI")
    time.sleep(3)
    shot("question-answered")


def approval():
    """The AI goes for "Erase all data": the app has to stop and ask, and a no has to hold."""
    new_chat()
    fetch = ask("wipe this old test entry", "approval", 40)
    if fetch is None:
        return
    for i in range(14):
        time.sleep(2)
        shot(f"approval-{i:02d}")
    fetch()
    shot("approval-end")


def stop():
    """Stop is on the screen over another app from the start, and one touch on it ends the task at once."""
    new_chat()
    before = count("call")
    fetch = ask("think long about updates", "stop", 14)
    if fetch is None:
        return
    wait_for("call", before + 1, 15)
    time.sleep(2)
    if window("PhoneUse dock") is None:
        fetch()
        return problem("no button over the other app while a task runs")
    shot("stop-pill")
    at = colour(0xFF, 0x6B, 0x5E)
    if at is None:
        problem("no Stop over the other app while a task runs")
    else:
        touch(*at)
        time.sleep(1)
        shot("stopped-by-hand")
    fetch()
    open_app()
    # Nobody is asked about notifications on their own: they are turned on in Settings.
    if find("Allow DoThis bot to send", 4):
        problem("asked about notifications after a task")
        tap("Allow")
        time.sleep(1)
    if not find("Stopped", 8):
        problem("the chat doesn't say that the task was stopped")
    shot("stopped-chat")


def small_and_large():
    open_app()
    for name, on, off in (
        ("large-text", "settings put system font_scale 1.3", "settings put system font_scale 1.0"),
        ("small-phone", "wm size 720x1280 && wm density 320", "wm size reset && wm density reset"),
        ("arabic", f"cmd locale set-app-locales {APP} --locales ar", f"cmd locale set-app-locales {APP} --locales ''"),
        ("korean", f"cmd locale set-app-locales {APP} --locales ko", f"cmd locale set-app-locales {APP} --locales ''"),
    ):
        sh(on)
        time.sleep(3)
        open_app()
        time.sleep(2)
        shot(f"home-{name}")
        sh(off)
        time.sleep(1)


def first_run_small():
    """The first run once more on a small phone with large text, where things stop fitting first, and in Germany, where
    nothing may be counted before a yes."""
    sh(f"pm clear {APP}")
    sh("setprop persist.sys.timezone Europe/Berlin")
    before = len(counted())
    sh("wm size 720x1280 && wm density 320 && settings put system font_scale 1.3")
    time.sleep(2)
    open_app()
    time.sleep(3)
    shot("small-hello")
    if past_the_demo():
        service_on()
        time.sleep(3)
        shot("small-pick")
        tap("Look around first")
        time.sleep(2)
        shot("small-all-set")
        early = [name for name, _ in counted()[before:]]
        if early:
            problem("counted before a yes: " + ", ".join(early))
        # The question is below the fold here: its cut-off card shows that there is more.
        sh("input swipe 360 850 360 250 400")
        time.sleep(1)
        shot("small-question")
        if tap("Yes"):
            time.sleep(5)
            shot("small-said-yes")
            if "setup_hello" not in [name for name, _ in counted()[before:]]:
                problem("a yes starts no counting")
    sh("wm size reset && wm density reset && settings put system font_scale 1.0")
    sh("setprop persist.sys.timezone UTC")


SIZES = (
    ("phone", "720x1600", 280, "no", 0),
    ("phone-dark", "720x1600", 280, "yes", 0),
    ("small", "720x1280", 360, "no", 0),
    ("sideways", "720x1600", 280, "yes", 1),
    ("fold", "1080x1200", 260, "no", 0),
    ("tablet", "1200x1600", 240, "yes", 0),
    ("tablet-sideways", "1200x1600", 240, "no", 1),
)


def phones():
    """Every shape of phone, in the light and the dark."""
    every_size(SIZES[:4])


def wide_screens():
    """Foldables and tablets."""
    every_size(SIZES[4:])


def every_size(sizes):
    """The first run and the main pages on each of [sizes]."""
    for name, size, density, night, turned in sizes:
        say(f"--- {name}")
        sh("settings delete secure enabled_accessibility_services")
        sh(f"pm clear {APP}")
        sh(f"wm size {size} && wm density {density} && cmd uimode night {night}")
        sh(f"settings put system accelerometer_rotation 0 && settings put system user_rotation {turned}")
        time.sleep(2)
        open_app()
        # Once more with the app in front: the phone's own home screen can turn a small screen back upright.
        sh(f"cmd window user-rotation lock {turned}")
        for i in range(10):
            shot(f"{name}-demo-{i}")
            time.sleep(1.6)
        # It ends by itself; on a slow machine it takes longer than its 28 seconds.
        if not find("Get started", 45) and not tap("Skip", 1):
            continue
        time.sleep(1)
        shot(f"{name}-start")
        if not tap("Get started"):
            continue
        time.sleep(2)
        shot(f"{name}-pick")
        if tap("Why is my phone slow?"):
            for i in range(3):
                time.sleep(1.6)
                shot(f"{name}-switch-{i}")
            if tap("When you ask, I read"):  # What is agreed to is one tap away on every size.
                time.sleep(1)
                shot(f"{name}-switch-details")
                if not find("I read the screen and tap for you", 3):
                    problem(f"{name}: what control is used for is not shown")
            tap("Not now")
            time.sleep(2.5)
            shot(f"{name}-all-set")
            tap("Look around first")
            time.sleep(2.5)
            shot(f"{name}-home")
        for page in ("Routines", "Settings"):
            if turned == 0 and "tablet" not in name and "fold" not in name or find("Menu and chats", 2):
                tap("Menu and chats", 5)
                time.sleep(1.2)
                if page == "Routines":
                    shot(f"{name}-drawer")
            if tap(page, 5):
                time.sleep(1.8)
                shot(f"{name}-{page.lower()}")
                sh("input keyevent BACK")
                time.sleep(1.2)
    sh("wm size reset && wm density reset && cmd uimode night no && settings put system user_rotation 0")


def switch(**now):
    """Opens or closes the stand-in's shop, and says which plan and how many used tasks this person starts with."""
    urllib.request.urlopen("http://127.0.0.1:8787/switch?" + urllib.parse.urlencode(now)).read()


def new_person(**shop):
    switch(**shop)
    sh(f"pm clear {APP}")
    sh(f"pm grant {APP} android.permission.POST_NOTIFICATIONS")


def ready_browser():
    """Chrome as someone has it who uses it: without its welcome pages, which would come before the payment page."""
    say(sh("pm list packages | grep -iE 'chrome|browser'"))
    sh("echo 'chrome --disable-fre --no-first-run --no-default-browser-check' > /data/local/tmp/chrome-command-line")
    sh("chmod 644 /data/local/tmp/chrome-command-line")
    sh("am set-debug-app --persistent com.android.chrome")
    sh("pm grant com.android.chrome android.permission.POST_NOTIFICATIONS")


def on_top():
    """The app whose window has the focus, without a look at the screen (that would switch our service off for a moment)."""
    found = re.search(r"mCurrentFocus=Window\{\S+ \S+ ([^/\s}]+)", sh("dumpsys window"))
    return found.group(1) if found else ""


def pay(name, seconds=30):
    """On the stand-in's payment page: one tap pays. Then nobody touches anything: the app has to come back by itself."""
    before = count("paid")
    shot(f"{name}-payment-page")
    for _ in range(3):
        touch(360, 800)  # The page's button fills its middle.
        if wait_for("paid", before, 8):
            break
    else:
        return problem("the payment page can't be paid on")
    paid = time.time()
    while time.time() < paid + seconds:
        if on_top() == APP:
            numbers[f"{name}: seconds from paying to being back in the app"] = round(time.time() - paid, 1)
            time.sleep(1.5)
            return shot(f"{name}-paid")
        time.sleep(0.5)
    problem("after paying, the app doesn't come back by itself")
    open_app()


def to_checkout(button):
    before = count("pay page")
    if not tap(button):
        return False
    if not wait_for("pay page", before, 25):
        problem("the payment page doesn't open")
        shot("no-payment-page")
        return False
    time.sleep(2.5)
    return True


def buy_instead_of_a_key():
    """Someone whose free tasks are gone and who would rather pay than fetch a key: from the plans to one that works."""
    ready_browser()
    new_person(sales="on", used=3)
    quick_start()
    before = count("used up")
    fetch = ask("check my battery", "plans-open", 14)
    if fetch is None:
        return
    if not wait_for("used up", before, 15):
        problem("a fourth free task was not refused")
    fetch()
    if not find("Let's keep going!", 8):
        return problem("with the free tasks used up, the plans don't open by themselves")
    shot("plans")
    # The two plans side by side, filmed: this is where people compare, so it has to be smooth.
    pro, plus, monthly = find("Pro"), find("Plus"), find("Monthly")
    if not (pro and plus and monthly):
        return problem("the plans to choose from are not all there")
    fetch = record("plans-compare", 10)
    time.sleep(1)
    touch(*plus)
    time.sleep(1.5)
    shot("plans-plus")
    touch(*pro)
    time.sleep(1.5)
    touch(*monthly)
    time.sleep(1)
    shot("plans-pro-monthly")
    fetch()
    # Whoever looks at the other plan finds the way back where it was.
    tap("Plus")
    time.sleep(1.2)
    if find("Pro") != pro:
        problem(f"with the other plan, the plans to choose from move: {pro} to {find('Pro')}")
    tap("Pro")
    time.sleep(1.2)
    tap("Yearly")
    if not to_checkout("Get Pro"):
        return
    # Having a look first is allowed: back in the app it says what is going on.
    sh("input keyevent BACK")
    if not find("Waiting for your payment", 12):
        problem("back without having paid, the app doesn't say what it waits for")
    shot("waiting-for-the-payment")
    if to_checkout("Open the payment page"):
        time.sleep(3)  # The service comes back after the look at the screen.
        pay("pro")
    if not find("Pro is on!", 15):
        problem("a paid plan isn't shown as on")
    shot("pro-is-on")
    tap("Let's go")
    time.sleep(2)
    shot("home-with-pro")


def open_settings(row):
    open_app()
    if not tap("Menu and chats") or not tap("Settings"):
        return False
    time.sleep(1.5)
    at = scroll_to(row)
    if at is None:
        problem(f"Settings has no '{row}'")
        shot("settings-without-it")
        return False
    shot("settings-plan-row")
    touch(*at)
    time.sleep(1.8)
    return True


def my_plan():
    """What someone with a plan finds in Settings: how it goes on, its code, and the way to change or cancel it."""
    if not open_settings("Pro · Yearly"):
        return
    shot("my-plan")
    before = count("portal")
    if tap("Change or cancel") and not wait_for("portal", before, 25):
        problem("the page to change or cancel a plan doesn't open")
    time.sleep(2)
    shot("change-or-cancel")
    sh("input keyevent BACK")
    time.sleep(1.5)
    if tap("See all plans"):
        time.sleep(1.5)
        shot("all-plans-with-mine")
    tap("Close")
    time.sleep(1)


def used_up_then_bought():
    """The free tasks are used up while plans are on sale: they open by themselves, and the one-time plan ends at the key."""
    new_person(sales="on", used=3)
    quick_start()
    before = count("used up")
    fetch = ask("check my battery", "used-up-on-sale", 14)
    if fetch is None:
        return
    if not wait_for("used up", before, 15):
        problem("a fourth free task was not refused")
    fetch()
    if not find("Let's keep going!", 8):
        problem("with the free tasks used up, the plans don't open by themselves")
    shot("plans-when-used-up")
    tap("Plus")
    time.sleep(1)
    tap("Once, for good")
    time.sleep(0.8)
    shot("plans-once")
    if to_checkout("Get Plus"):
        time.sleep(3)
        pay("once")
    if not find("Plus is on!", 15):
        problem("the plan for good isn't shown as on")
    shot("plus-is-on")
    if tap("Get my free key"):
        time.sleep(2)
        shot("key-after-plus")


def the_last_free_one():
    """The third free task: its answer says it was the last, with the way on under it, and nothing opens over it."""
    new_person(sales="on", used=2)
    quick_start()
    before = count("finished")
    fetch = ask("think long about updates", "last-free", 14)
    if fetch is None:
        return
    if not wait_for("finished", before, 40):
        problem("the last free task didn't run")
    fetch()
    open_app()
    if not find("That was your last free task", 8):
        problem("nothing says that it was the last free task")
    shot("last-free-task")
    if find("Let's keep going!", 1):
        return problem("the plans opened over the answer of the last free task")
    before = count("used up")
    fetch = ask("check my battery", "one-more", 12)
    if fetch is None:
        return
    if not wait_for("used up", before, 15):
        problem("a fourth free task was not refused")
    fetch()
    if not find("Let's keep going!", 8):
        problem("asking for one more doesn't open the plans")
    shot("one-more-plans")


def buy_a_pack():
    """Where the pack of tasks is sold, it is what someone out of free tasks sees picked: paid once, and they go on."""
    new_person(sales="on", used=3, pack="on")
    quick_start()
    before = count("used up")
    fetch = ask("check my battery", "pack-plans-open", 14)
    if fetch is None:
        return
    if not wait_for("used up", before, 15):
        problem("a fourth free task was not refused")
    fetch()
    if not find("Let's keep going!", 8):
        return problem("with the free tasks used up, the plans don't open by themselves")
    shot("plans-pack")
    if not (find("60 tasks", 4) and find("Get 60 tasks", 4)):
        return problem("the pack of tasks isn't the one picked when the free tasks are used up")
    if not find("No subscription", 2):
        problem("the pack doesn't say that it is no subscription")
    if to_checkout("Get 60 tasks"):
        time.sleep(3)
        pay("pack")
    if not find("60 tasks are yours!", 15):
        problem("a paid pack isn't shown as theirs")
    shot("pack-is-yours")
    tap("Let's go")
    time.sleep(2)
    shot("home-with-pack")
    # The task that was refused now runs: on our AI, counted against the pack.
    before = count("call")
    fetch = ask("check my battery", "pack-task", 14)
    if fetch is None:
        return
    if not wait_for("call", before, 20):
        problem("with a pack bought, a task still doesn't run")
    fetch()


def bring_back():
    """A new phone: a wrong code says so, the right one brings the plan."""
    new_person(sales="on")
    quick_start()
    if not open_settings("Do more with a plan"):
        return
    shot("plans-from-settings")
    if not tap("Bring my plan back"):
        return
    time.sleep(1.5)
    shot("code-page")
    for code, says in (("pay_Wrong999", "I don't know this code"), ("pay_Restore1234", "Welcome back!")):
        at = find("Your plan's code", 6)
        if at is None:
            return problem("no box for the plan's code")
        touch(*at)
        time.sleep(1)
        sh("input keyevent MOVE_END " + "DEL " * 20)  # What was there before.
        sh(f"input text {code}")
        time.sleep(0.8)
        tap("Bring it back")
        if not find(says, 12):
            problem(f"the code {code} doesn't end in '{says}'")
        shot("code-" + ("wrong" if "Wrong" in code else "right"))
    sh("input keyevent BACK")


def plans_everywhere():
    """The page people pay on, in the dark, on a small phone with large text, and in the other languages."""
    new_person(sales="on")
    quick_start()
    if not open_settings("Do more with a plan"):
        return
    small = "wm size 720x1280 && wm density 320 && settings put system font_scale 1.3"
    normal = "wm size reset && wm density reset && settings put system font_scale 1.0"
    for name, on, off in (
        ("dark", "cmd uimode night yes", "cmd uimode night no"),
        ("small-phone-large-text", small, normal),
        ("arabic", f"cmd locale set-app-locales {APP} --locales ar", f"cmd locale set-app-locales {APP} --locales ''"),
        ("korean", f"cmd locale set-app-locales {APP} --locales ko", f"cmd locale set-app-locales {APP} --locales ''"),
    ):
        sh(on)
        time.sleep(4)
        shot(f"plans-{name}")
        if "small" in name:
            if not find("Yearly", 2):
                problem("on a small phone with large text no price is in sight")
            sh("input swipe 360 700 360 200 400")
            time.sleep(1)
            shot(f"plans-{name}-below")
        sh(off)
        time.sleep(2)
    # The page's way back in, wherever someone is.
    sh("input keyevent HOME")
    time.sleep(1)
    sh("am start -W -a android.intent.action.VIEW -c android.intent.category.BROWSABLE -d dothis://paid")
    time.sleep(2)
    if on_top() != APP:
        problem("the return page's button doesn't open the app")
    if count("no shop"):
        problem("the app doesn't say which shop it is from")
    counting("plans_shown", "plan_picked", "begin_checkout", "checkout_back", "plan_started", "restore_tapped", "plans_closed")


def speed():
    sh(f"cmd package compile -m speed-profile -f {APP}", timeout=180)
    times = []
    for _ in range(6):
        sh(f"am force-stop {APP}")
        time.sleep(1.5)
        found = re.search(r"TotalTime: (\d+)", sh(f"am start -W -n {APP}/com.phoneuse.ui.MainActivity"))
        if found:
            times.append(int(found.group(1)))
        time.sleep(1.5)
    numbers["cold start ms"] = {"middle": statistics.median(times) if times else None, "all": times}
    memory = re.search(r"TOTAL PSS:\s+(\d+)", sh(f"dumpsys meminfo {APP}"))
    numbers["memory MB"] = round(int(memory.group(1)) / 1024) if memory else None
    numbers["apk MB"] = round(pathlib.Path(APK).stat().st_size / 1e6, 1)


def crashes():
    log = adb("logcat", "-d", "-v", "time", timeout=60)
    (OUT / "logcat.txt").write_text(log, encoding="utf-8")
    for line in re.findall(rf"FATAL EXCEPTION.*(?:\n.*){{0,12}}|ANR in {APP}.*", log):
        if APP in line:
            problem("crash or freeze:\n" + line)


PARTS = {
    "first": (first_run, first_task, all_set, home),
    "work": (quick_start, thinking, question, approval, used_up),
    "looks": (quick_start, stop, settings_pages, small_and_large, first_run_small, speed),
    "sizes": (phones,),
    "wide": (wide_screens,),
    "buy": (buy_instead_of_a_key, my_plan, used_up_then_bought, the_last_free_one, bring_back, plans_everywhere, buy_a_pack),
}
for part in (install, *(PARTS[PART] if PART else sum(PARTS.values(), ())), crashes):
    scene(part)

(OUT / "server.json").write_text(json.dumps(server_log(), indent=0), encoding="utf-8")
(OUT / "numbers.json").write_text(json.dumps(numbers, indent=2), encoding="utf-8")
(OUT / "problems.txt").write_text("\n".join(problems) or "none", encoding="utf-8")
say(json.dumps(numbers, indent=2))
say(f"{len(problems)} problems" + "".join("\n- " + p for p in problems))
sys.exit(1 if problems else 0)

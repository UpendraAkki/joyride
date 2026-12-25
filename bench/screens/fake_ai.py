"""A stand-in for our server, for the screen check (walk.py): it answers like server/ does, and its "AI" follows a
written list of moves. No real server, AI or key is touched, so the check costs nothing and always runs the same way.

A build made with -PhostedBase=http://10.0.2.2:8787/v1/ talks to it from the emulator.
"""
import json
import pathlib
import re
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

PORT = 8787
LIMIT = 3
HERE = f"http://10.0.2.2:{PORT}"  # this computer, as the emulator calls it
SETTINGS = "com.android.settings"

# What the "AI" does for a request that contains the words: open an app, tap what starts with a label (scrolling down
# to find it), press a key, think for some seconds, ask, or finish with (summary, follow-up).
SCRIPTS = {
    "phone slow": [
        ("open", SETTINGS),
        ("tap", "Storage"),
        ("scroll", "down"),
        ("key", "back"),
        ("tap", "Battery"),
        ("finish", "Storage is the cause: it's nearly full, and that slows everything down. Safest to clear: "
                   "**videos you've backed up** (6.2 GB), **old downloads** (2.1 GB) and **app caches** (1.4 GB). "
                   "I haven't deleted anything.", "Want me to open the old downloads so you can check them?"),
    ],
    "think long": [
        ("open", SETTINGS),
        ("think", 14),
        ("finish", "Your phone is up to date.", ""),
    ],
    "which one": [
        ("ask", "Which Sam should I text?", ["Sam Lee", "Sam Carter", "Neither"]),
        ("finish", "Got it. I'll remember which Sam you mean.", ""),
    ],
    # The app itself must stop this tap and ask first, whatever the AI says.
    "wipe": [
        ("open", SETTINGS),
        ("tap", "System"),
        ("tap", "Reset options"),
        ("tap", "Erase all data"),
        ("finish", "I left everything as it was.", ""),
    ],
}

ELEMENT = re.compile(r'^\[(\d+)\] (\S+) "(.*)"(.*?) \((\d+),(\d+)\)$', re.M)
log_lock = threading.Lock()
log = []          # what happened, for walk.py: (seconds, kind, text)
tasks = {}        # task id -> [script, next move, scrolls for this move]
used = set()      # task ids that count as a free task
started = time.time()

# The shop: walk.py opens and empties it with /switch. A checkout is paid with one tap on its page; no money anywhere.
# "pack": whether the pack of tasks is sold too; "tasks": what this person has bought in packs.
shop = {"sales": False, "bought": None, "opened": {}, "paid": set(), "pack": False, "tasks": 0}
PLANS = ["dothis_plus_monthly", "dothis_plus_yearly", "dothis_own_it", "dothis_pro_monthly", "dothis_pro_yearly"]
PACK = "dothis_pack_60"
RESTORES = "pay_Restore1234"
RETURN_PAGE = pathlib.Path(__file__).resolve().parents[2] / "server" / "src" / "page.ts"


def bought(product, code):
    once = product == "dothis_own_it"
    return {"product": product, "shop": "web", "code": code, "goes_on": "for_good" if once else "renews",
            **({} if once else {"at": "2027-12-24T10:00:00.000Z"})}


def page(title, body):
    return ('<!doctype html><meta name="viewport" content="width=device-width, initial-scale=1">'
            f"<title>{title}</title><style>body{{margin:0;font:18px sans-serif;text-align:center}}"
            "a{position:fixed;left:8%;right:8%;top:30%;height:40%;background:#1a7f37;color:#fff;font-size:30px;border-radius:20px;"
            f"display:flex;align-items:center;justify-content:center;text-decoration:none}}</style><h2>{title}</h2>{body}")


def return_page():
    """The real one, out of the server's source."""
    html = re.search(r"const html = `(.*?)`;", RETURN_PAGE.read_text(encoding="utf-8"), re.S).group(1)
    return html.replace("${title}", "Thank you!").replace("${line}", "Your plan is on. Go back to the app and just say what you need.")


def note(kind, text=""):
    with log_lock:
        log.append((round(time.time() - started, 2), kind, text))
    print(f"{time.time() - started:7.2f} {kind} {text}", flush=True)


def texts(message):
    content = message.get("content")
    if isinstance(content, str):
        yield content
    elif isinstance(content, list):
        for part in content:
            if part.get("type") == "text":
                yield part["text"]


def script_for(messages):
    for message in reversed(messages):
        if message.get("role") != "user":
            continue
        for text in texts(message):
            for words, moves in SCRIPTS.items():
                if words in text.lower():
                    return moves
    return SCRIPTS["phone slow"]


def screen_of(messages):
    for message in reversed(messages):
        for text in reversed(list(texts(message))):
            if re.search(r"app: \S+ \| screen \d+x\d+", text):
                return text[text.rindex("app: "):]
    return ""


def next_call(task, messages):
    """The next tool call as (name, arguments) and how long the "AI" takes to come up with it."""
    if task not in tasks:
        tasks[task] = [script_for(messages), 0, 0]
    state = tasks[task]
    moves, at, scrolls = state
    move = moves[min(at, len(moves) - 1)]
    screen = screen_of(messages)
    wait = 1.1
    if move[0] == "think":
        wait = move[1]
        state[1] += 1
        move = moves[state[1]]
    if move[0] == "tap":
        for index, _, label, flags, *_ in ELEMENT.findall(screen):
            if label.startswith(move[1]):
                state[1], state[2] = state[1] + 1, 0
                return ("tap", {"index": int(index)}), wait
        if scrolls < 6:
            state[2] += 1
            return ("scroll", {"direction": "down", "amount": "half"}), wait
        note("lost", f"{move[1]!r} is not on the screen")
        return ("finish", {"summary": f"I couldn't find {move[1]}.", "follow_up": "", "success": False}), wait
    if move[0] != "finish":
        state[1] += 1
    if move[0] == "open":
        return ("open_app", {"package": move[1], "fresh": True}), wait
    if move[0] == "scroll":
        return ("scroll", {"direction": move[1], "amount": "half"}), wait
    if move[0] == "key":
        return ("press_key", {"key": move[1]}), wait
    if move[0] == "ask":
        return ("ask_user", {"question": move[1], "options": move[2]}), wait
    return ("finish", {"summary": move[1], "follow_up": move[2]}), wait


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *_):
        pass

    def answer(self, body, status=200):
        data = json.dumps(body).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def html(self, text):
        data = text.encode()
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def usage(self, **also):
        mine = shop["bought"]
        limit = LIMIT + shop["tasks"]
        view = {"plan": "trial", "used": min(len(used), limit), "limit": limit, "resets_at": None, "sales": shop["sales"]}
        if shop["tasks"]:
            view["pack_tasks"] = shop["tasks"]
        if mine:
            pro = mine["product"].startswith("dothis_pro")
            view.update(plan="pro" if pro else "plus", used=len(used) if pro else 0, limit=300 if pro else 0,
                        resets_at="2027-01-01T00:00:00.000Z" if pro else None, bought=mine)
        return {**view, **also}

    def do_GET(self):
        address = urlsplit(self.path)
        path = address.path
        if path == "/log":
            with log_lock:
                return self.answer(log)
        if path == "/switch":
            now = {k: v[0] for k, v in parse_qs(address.query, keep_blank_values=True).items()}
            shop["sales"] = now.get("sales") == "on"
            shop["bought"] = bought(now["bought"], "sub_Test12345") if now.get("bought") else None
            shop["pack"] = now.get("pack") == "on"
            shop["tasks"] = 0
            used.clear()
            used.update(f"before-{i}" for i in range(int(now.get("used", 0))))
            note("switch", address.query)
            return self.answer(self.usage())
        if path.startswith("/pay/"):
            checkout = path.split("/")[2]
            if path.endswith("/done"):
                shop["paid"].add(checkout)
                product = shop["opened"][checkout]
                if product == PACK:
                    # No plan: sixty more tasks.
                    shop["tasks"] += 60
                else:
                    shop["bought"] = bought(product, ("pay_" if product == "dothis_own_it" else "sub_") + checkout.replace("_", ""))
                note("paid", product)
                return self.html(return_page())
            note("pay page", shop["opened"].get(checkout, "unknown"))
            return self.html(page("Stand-in checkout", f'<p>{shop["opened"].get(checkout)}</p><a href="/pay/{checkout}/done">Pay</a>'))
        if path == "/portal":
            note("portal")
            return self.html(page("Stand-in receipts", f"<p>{RESTORES}</p>"))
        if path == "/v1/config":
            if self.headers.get("X-Shop") != "web":
                note("no shop", str(self.headers.get("X-Shop")))
            products = PLANS + ([PACK] if shop["pack"] else [])
            return self.answer({"sales": shop["sales"], "prices": None, "portal": HERE + "/portal", "products": products})
        if path == "/v1/usage":
            return self.answer(self.usage())
        if path == "/v1/openai/models":
            return self.answer({"data": [{"id": "gemini-flash-lite-latest"}]})
        self.answer({"error": "not_found"}, 404)

    def do_POST(self):
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0))
        path = self.path.split("?")[0]
        if path in ("/v1/checkout", "/v1/checkout/check", "/v1/restore", "/v1/manage"):
            return self.sell(path, json.loads(body or b"{}"))
        if path == "/v1/register":
            note("register")
            return self.answer({"token": "stand-in", "install_id": "stand-in", **self.usage()})
        if path == "/v1/openai/chat/completions":
            return self.chat(json.loads(body))
        note("unknown", path)
        self.answer({"error": "not_found"}, 404)

    def sell(self, path, asked):
        if path == "/v1/checkout":
            if not shop["sales"]:
                return self.answer({"error": "not_on_sale"}, 403)
            checkout = f"cks_{len(shop['opened']) + 1}abc"
            shop["opened"][checkout] = asked["productId"]
            note("checkout", asked["productId"])
            return self.answer({"id": checkout, "url": f"{HERE}/pay/{checkout}"})
        if path == "/v1/checkout/check":
            return self.answer(self.usage(done=asked["id"] in shop["paid"]))
        if path == "/v1/restore":
            note("restore", asked["code"])
            if asked["code"] != RESTORES:
                return self.answer({"error": "unknown_code"}, 404)
            shop["bought"] = bought("dothis_own_it", RESTORES)
            return self.answer(self.usage())
        note("manage")
        return self.answer({"url": HERE + "/portal"})

    def chat(self, request):
        names = {t["function"]["name"] for t in request.get("tools") or []}
        task = self.headers.get("X-Task-Id") or "none"
        if "open_app" in names:
            if task not in used and not shop["bought"] and len(used) >= LIMIT + shop["tasks"]:
                note("used up")
                return self.answer({"error": "limit", **self.usage()}, 402)
            used.add(task)
            (name, arguments), wait = next_call(task, request["messages"])
            note("call", f"{name} {json.dumps(arguments)[:120]}")
            time.sleep(wait)
            delta = {"role": "assistant", "tool_calls": [{
                "index": 0, "id": f"call_{time.time_ns()}", "type": "function",
                "function": {"name": name, "arguments": json.dumps(arguments)},
            }]}
            reason = "tool_calls"
        else:
            note("plain", (next(iter(texts(request["messages"][-1])), "") or "")[:80].replace("\n", " "))
            time.sleep(0.6)
            delta, reason = {"role": "assistant", "content": "OK"}, "stop"
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Connection", "close")
        self.end_headers()
        base = {"id": "stand-in", "object": "chat.completion.chunk", "model": request.get("model")}
        usage = {"prompt_tokens": 1000, "completion_tokens": 20, "total_tokens": 1020}
        for choice, extra in (({"index": 0, "delta": delta}, {}), ({"index": 0, "delta": {}, "finish_reason": reason}, {"usage": usage})):
            self.wfile.write(b"data: " + json.dumps({**base, "choices": [choice], **extra}).encode() + b"\n\n")
        self.wfile.write(b"data: [DONE]\n\n")
        self.wfile.flush()
        self.close_connection = True
        if names and name == "finish":
            note("finished")


if __name__ == "__main__":
    server = ThreadingHTTPServer(("0.0.0.0", int(sys.argv[1]) if len(sys.argv) > 1 else PORT), Handler)
    server.daemon_threads = True
    note("ready", str(server.server_address[1]))
    server.serve_forever()

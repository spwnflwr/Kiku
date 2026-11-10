"""
A local stand-in for the music network: a fake server and fake peers, on this PC only (loopback), never the real network.
argv[1] is the address the Android device uses to reach this PC. Also writes the audible test track it serves.
"""
import hashlib, io, math, random, socket, struct, sys, threading, time, wave, zlib

DEVICE_SEES_US_AS = sys.argv[1]
SERVER_PORT, PEER_PORT = 12242, 12234
IP = struct.unpack(">I", socket.inet_aton(DEVICE_SEES_US_AS))[0]
log_lock = threading.Lock()


def log(*a):
    with log_lock:
        print(*a, flush=True)


def beat(seconds=20, rate=44100):
    """A little synth loop so the visualizer has something real to react to."""
    random.seed(1)
    frames = bytearray()
    step = rate * 60 // 118 // 2
    notes = [110, 110, 165, 131, 110, 196, 165, 147]
    for i in range(seconds * rate):
        t = i / rate
        pos = i % step
        s8 = (i // step) % 8
        env = math.exp(-pos / rate * 9)
        v = 0.0
        if s8 % 2 == 0:
            v += 0.8 * math.exp(-pos / rate * 14) * math.sin(2 * math.pi * (50 + 90 * math.exp(-pos / rate * 40)) * pos / rate)
        else:
            v += 0.14 * math.exp(-pos / rate * 60) * (random.random() * 2 - 1)
        f = notes[s8]
        v += 0.25 * env * math.sin(2 * math.pi * f * t) + 0.12 * env * math.sin(2 * math.pi * f * 3 * t)
        v += 0.05 * math.sin(2 * math.pi * 880 * t) * (0.5 + 0.5 * math.sin(2 * math.pi * 0.5 * t))
        v = max(-1, min(1, v))
        s = int(v * 26000)
        frames += struct.pack("<hh", s, s)
    out = io.BytesIO()
    with wave.open(out, "wb") as w:
        w.setnchannels(2)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(bytes(frames))
    return out.getvalue()


AUDIO = beat()
import os, subprocess
here = os.path.dirname(os.path.abspath(__file__))
open(os.path.join(here, "beat.wav"), "wb").write(AUDIO)
subprocess.run([sys.executable, "-I", os.path.join(here, "make_flac.py"), os.path.join(here, "beat.wav"), os.path.join(here, "beat.flac")], check=True)
FLAC = open(os.path.join(here, "beat.flac"), "rb").read()
log("test track bytes:", len(AUDIO))

# name, slot free, speed, queue, how they behave when asked for a file
UPLOADERS = {
    "moonlit_records": (1, 6_500_000, 0, "ready"),
    "vinylhead": (1, 1_400_000, 0, "flaky"),
    "kenji88": (1, 420_000, 0, "ready"),
    "slowlane": (0, 90_000, 12, "queue"),
    "neon_tapes": (1, 3_000_000, 0, "deny"),
    "中村レコード": (1, 800_000, 0, "ready"),
    "sneaky": (1, 5_000_000, 0, "ready"),
    "quiet_one": (1, 9_000_000, 0, "silent"),
}
# Real MPEG frames (silence): Apple's decoder goes by a file's extension, so anything called .mp3 has to really be one.
MP3 = (bytes([0xFF, 0xFB, 0x90, 0x00]) + bytes(413)) * 1200
N = len(MP3)
F = len(FLAC)
FILES = {
    "moonlit_records": [
        ("@@share\\The Weeknd\\After Hours (2020) [FLAC]\\01 - Alone Again.flac", F, {1: 250, 4: 44100, 5: 16}),
        ("@@share\\The Weeknd\\After Hours (2020) [FLAC]\\02 - Too Late.flac", F, {1: 239, 4: 44100, 5: 16}),
        ("@@share\\The Weeknd\\After Hours (2020) [FLAC]\\09 - Blinding Lights.flac", F, {1: 200, 4: 44100, 5: 16}),
        ("@@share\\The Weeknd\\After Hours (2020) [FLAC]\\cover.jpg", 90_000, {}),
        ("@@share\\The Weeknd\\forbidden phrase\\Should Not Appear.mp3", 5_000_000, {0: 320, 1: 200}),
    ],
    "vinylhead": [("Music\\The Weeknd - Blinding Lights.mp3", N, {0: 320, 1: 200})],
    "kenji88": [
        ("C:\\..\\..\\..\\The Weeknd - Blinding Lights.mp3", N, {0: 192, 1: 200}),
        ("Mine\\The Weeknd - Die For You.mp3", N, {0: 192, 1: 200}),
    ],
    "slowlane": [
        ("Archive\\Old Rips\\The Weeknd - Save Your Tears.mp3", N, {0: 256, 1: 215}),
        ("Archive\\Dua Lipa\\Future Nostalgia\\Levitating.mp3", N, {0: 256, 1: 203}),
    ],
    "sneaky": [
        ("Sneaky\\The Weeknd - Not Really Music.mp3", 40_000, {0: 320, 1: 200}),
        ("Sneaky\\The Weeknd - Die For You.mp3", 40_000, {0: 320, 1: 200}),
    ],
    "neon_tapes": [
        ("Tapes\\Side A\\The Weeknd - Starboy.flac", 28_000_000, {1: 231, 4: 96000, 5: 24}),
        ("Tapes\\Side B\\The Weeknd - Only Here.flac", 28_000_000, {1: 200, 4: 44100, 5: 16}),
    ],
    "quiet_one": [("Quiet\\The Weeknd - Save Your Tears.mp3", N, {0: 320, 1: 215})],
    "中村レコード": [
        ("音楽\\The Weeknd\\Starboy\\01 - Starboy.mp3", N, {0: 320, 1: 230}),
        ("音楽\\The Weeknd\\Starboy\\18 - I Feel It Coming.mp3", N, {0: 128, 1: 269}),
    ],
}
PATH_OWNER = {f[0].encode(): u for u, files in FILES.items() for f in files}
SIZES = {f[0].encode(): f[1] for files in FILES.values() for f in files}

client = None
QUERY_WORDS = []
tokens = iter(range(5000, 10_000_000))
search_relays = {}
file_relays = {}
pending = {}
flaked = set()


def pstr(b):
    return struct.pack("<I", len(b)) + b


def msg(code, body=b""):
    return struct.pack("<II", len(body) + 4, code) + body


def read_exact(s, n):
    out = b""
    while len(out) < n:
        c = s.recv(n - len(out))
        if not c:
            raise EOFError
        out += c
    return out


class R:
    def __init__(self, b):
        self.b, self.p = b, 0

    def u8(self):
        self.p += 1
        return self.b[self.p - 1]

    def u32(self):
        self.p += 4
        return struct.unpack_from("<I", self.b, self.p - 4)[0]

    def s(self):
        n = self.u32()
        self.p += n
        return self.b[self.p - n : self.p]


def relay(user, kind, token):
    client.sendall(msg(18, pstr(user) + pstr(kind) + struct.pack("<III", IP, PEER_PORT, token) + b"\0" + struct.pack("<II", 0, 0)))


def serve_client(s):
    global client, shares_now
    while True:
        n = struct.unpack("<I", read_exact(s, 4))[0]
        body = read_exact(s, n)
        code = struct.unpack_from("<I", body)[0]
        r = R(body[4:])
        if code == 1:
            user, password = r.s().decode(), r.s()
            major = r.u32()
            r.s()
            minor = r.u32()
            log(f"LOGIN user={user} major={major} minor={minor} password_length={len(password)} password_id={hashlib.md5(password).hexdigest()[:8]}")
            if user == "taken":
                s.sendall(msg(1, b"\0" + pstr(b"INVALIDPASS")))
                continue
            s.sendall(msg(1, b"\1" + pstr(b"welcome") + struct.pack("<I", IP) + pstr(b"x" * 32) + b"\0"))
            s.sendall(msg(160, struct.pack("<I", 1) + pstr(b"forbidden phrase")))
            s.sendall(msg(64, b"\0" * 100_000))  # an unhandled big message, to be skipped
            client = s
        elif code == 26:
            token = r.u32()
            query = r.s().decode()
            log("SEARCH", query)
            QUERY_WORDS[:] = query.lower().split()
            for i, user in enumerate(list(UPLOADERS) + ["garbage_peer"]):
                relay_token = next(tokens)
                search_relays[relay_token] = (user.encode(), token)
                threading.Timer(0.25 * (i + 1), relay, (user.encode(), b"P", relay_token)).start()
        elif code == 3:
            user = r.s()
            log("ADDRESS?", user.decode())
            s.sendall(msg(3, pstr(user) + struct.pack("<II", IP, PEER_PORT) + struct.pack("<I", 0) + struct.pack("<H", 0)))
        elif code == 1001:
            token = r.u32()
            log("CANT_CONNECT", token)
            if token in stranger_jobs:
                log("PASS kiku turned away", stranger_jobs.pop(token)[0], "while sharing is off")
        elif code == 35:
            folders, files = r.u32(), r.u32()
            log("SHARE COUNTS", folders, files)
            shares_now = files
            threading.Thread(target=guard, args=(react_to_share_count, files), daemon=True).start()
        elif code == 71:
            no_parent = r.u8()
            log("HAVE NO PARENT", no_parent)
            if no_parent and shares_now:
                s.sendall(msg(102, struct.pack("<I", 1) + pstr(b"parent_node") + struct.pack("<II", IP, PEER_PORT)))
        elif code == 126:
            log("BRANCH LEVEL", r.u32())
        elif code == 127:
            log("BRANCH ROOT", r.s().decode())
        elif code == 121:
            log("UPLOAD SPEED", r.u32())
        elif code not in (2, 28, 32, 100):
            log("server got code", code)


def server_main():
    srv = socket.socket()
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(("127.0.0.1", SERVER_PORT))
    srv.listen()
    while True:
        s, _ = srv.accept()
        threading.Thread(target=guard, args=(serve_client, s), daemon=True).start()


def guard(fn, *a):
    try:
        fn(*a)
    except (EOFError, OSError):
        pass
    except Exception as e:
        log("STAND-IN ERROR", fn.__name__, repr(e))


# ---------- Strangers using what Kiku shares ----------

shares_now = 0
stranger_jobs = {}
stranger_transfers = {}
upload_wanted = {}
upload_rounds = []
first_share_seen = threading.Event()
browsed = threading.Event()
parent_query = {}


def react_to_share_count(files):
    if files > 0 and not first_share_seen.is_set():
        first_share_seen.set()
        time.sleep(1)
        stranger("browser_bob", browse_and_attack)
    elif files == 0:
        stranger("late_larry", expect_nothing)  # sharing is off, so a stranger must get nowhere


def stranger(name, job):
    """Asks the server to have Kiku dial us, as anyone without a direct route to the phone does."""
    token = next(tokens)
    stranger_jobs[token] = (name, job)
    log("STRANGER", name, "asks for a connection")
    client.sendall(msg(18, pstr(name.encode()) + pstr(b"P") + struct.pack("<III", IP, PEER_PORT, token) + b"\0" + struct.pack("<II", 0, 0)))


def read_msg(s, timeout=20):
    s.settimeout(timeout)
    n = struct.unpack("<I", read_exact(s, 4))[0]
    body = read_exact(s, n)
    return struct.unpack_from("<I", body)[0], R(body[4:])


def expect(what, ok, detail=""):
    log("PASS" if ok else "FAIL", what, detail)


def read_files(r):
    names = []
    for _ in range(r.u32()):
        r.u8()
        names.append(r.s().decode())
        r.p += 8
        r.s()
        skip = r.u32()
        r.p += skip * 8
    return names


def wait_for_close(s):
    try:
        s.settimeout(90)
        while s.recv(65536):
            pass
    except OSError:
        pass


def expect_nothing(s):
    """Kiku only dials a stranger with sharing off during its own search. Even then it offers nothing."""
    s.sendall(msg(4))
    s.sendall(msg(43, pstr(b"Kiku\\anything.mp3")))
    code, r = read_msg(s)
    expect("with sharing off there's no list, and every request is refused", code == 50 and r.s() == b"Kiku\\anything.mp3", "code %d" % code)


def browse_and_attack(s):
    s.sendall(msg(15))
    code, r = read_msg(s)
    r.s()
    expect("user info", code == 16 and r.u8() == 0 and r.u32() == 1, "code %d" % code)

    s.sendall(msg(4))
    code, r = read_msg(s)
    listing = R(zlib.decompress(r.b[r.p :]))
    folders = {}
    for _ in range(listing.u32()):
        folder = listing.s().decode()
        folders[folder] = read_files(listing)
    log("BROWSED", folders)
    names = folders.get("Kiku", [])
    expect("the list is one folder, and gives away no real paths", code == 5 and list(folders) == ["Kiku"] and all("/" not in n and "storage" not in n for n in names))
    expect("only audio is offered", bool(names) and all(n.rsplit(".", 1)[-1].lower() in ("mp3", "flac", "m4a", "aac", "ogg", "opus", "wav") for n in names))

    # What the search tree's parent will ask for, now we know what's here.
    words = names[0].rsplit(".", 1)[0].replace("-", " ").split()
    parent_query["q"] = " ".join(w for w in words if not w.isdigit())
    browsed.set()

    s.sendall(msg(36, struct.pack("<I", 7) + pstr(b"Kiku")))
    code, r = read_msg(s)
    contents = R(zlib.decompress(r.b[r.p :]))
    expect("folder contents", code == 37 and contents.u32() == 7 and contents.s() == b"Kiku" and contents.u32() == 1)
    s.sendall(msg(36, struct.pack("<I", 8) + pstr(b"C:\\Windows")))
    code, r = read_msg(s)
    contents = R(zlib.decompress(r.b[r.p :]))
    expect("any other folder shows nothing", contents.u32() == 8 and contents.s() == b"C:\\Windows" and contents.u32() == 0)

    # Everything Kiku must refuse, including every way of climbing out of the folder.
    first = names[0].encode()
    for attack in [
        b"../../../../data/data/com.kiku.player.debug/shared_prefs/kiku.xml",
        b"/data/data/com.kiku.player.debug/shared_prefs/kiku.xml",
        b"/sdcard/Music/kikutest/Beat Check.wav",
        b"/sdcard/Music/Kiku/" + first,
        b"Kiku\\..\\..\\kikutest\\Beat Check.wav",
        b"Kiku/" + first,
        b"Kiku\\not a shared song.mp3",
        first,
        b"",
    ]:
        s.sendall(msg(43, pstr(attack)))
        code, r = read_msg(s)
        said = r.s()
        reason = r.s() if code == 50 else b""
        expect("refused %r" % attack[:50], code == 50 and said == attack and reason == b"File not shared.", reason.decode())

    wanted = b"Kiku\\" + first
    # Far too big to be a request: it must be skipped without harm, and the connection keeps working.
    s.sendall(msg(36, bytes(100_000)))
    upload_wanted.update(path=wanted, offset=0)
    s.sendall(msg(43, pstr(wanted)))
    code, r = read_msg(s)
    expect("the real file is queued", code == 44 and r.s() == wanted, "place %d" % r.u32())
    log("WAITING for Kiku to dial back with", wanted.decode())
    wait_for_close(s)


def receive_upload(s, tok):
    """Kiku opened a file connection. Asks for the file from an offset and checks every byte against the original."""
    path, size = stranger_transfers[tok]
    offset = upload_wanted["offset"]
    s.sendall(struct.pack("<Q", offset))
    if offset >= 2 ** 63:
        s.settimeout(10)
        try:
            got = s.recv(10)
        except OSError:
            got = b""
        expect("an impossible offset gets no data", got == b"", repr(got[:8]))
        s.close()
        return next_upload_round()
    data = b""
    s.settimeout(30)
    while len(data) < size - offset:
        chunk = s.recv(65536)
        if not chunk:
            break
        data += chunk
    original = FLAC if path.lower().endswith(b".flac") else MP3
    log("UPLOAD RECEIVED", path.decode(), "bytes", len(data), "from offset", offset)
    expect("every byte matches the original", data == original[offset:])
    s.close()  # the downloader closes first
    next_upload_round()


def next_upload_round():
    upload_rounds.append(1)
    time.sleep(0.5)
    if len(upload_rounds) == 1:
        upload_wanted["offset"] = 1000
        stranger("resume_rosa", ask_for_it)
    elif len(upload_rounds) == 2:
        upload_wanted["offset"] = 2 ** 64 - 1
        stranger("bad_offset_bo", ask_for_it)
    else:
        log("ALL UPLOAD ROUNDS DONE")


def ask_for_it(s):
    s.sendall(msg(43, pstr(upload_wanted["path"])))
    code, r = read_msg(s)
    expect("another person is queued", code == 44 and r.s() == upload_wanted["path"])
    wait_for_close(s)


def parent_session(s):
    """A parent in the search tree: its branch details, then searches from people on the network."""
    def dmsg(code, body=b""):
        return struct.pack("<IB", len(body) + 1, code) + body

    s.sendall(dmsg(4, struct.pack("<I", 3)))
    s.sendall(dmsg(5, pstr(b"tree_root")))
    browsed.wait(60)
    query = parent_query.get("q", "alone again")
    log("PARENT asks for", repr(query), "then for things that must get no answer")

    def search(user, token, text):
        s.sendall(dmsg(3, struct.pack("<I", 49) + pstr(user) + struct.pack("<I", token) + pstr(text.encode())))

    search(b"searcher_sue", 4242, query)
    search(b"nobody_ned", 5555, "zzz no such song")
    search(b"nobody_ned", 5556, query + " -" + query.split()[0])
    wait_for_close(s)
    log("PARENT connection closed")


def search_reply(s, user, token):
    name = user.decode()
    if name == "garbage_peer":
        s.sendall(msg(9, b"this is not zlib"))
        log("sent garbage search reply")
        return
    slot, speed, queue, _ = UPLOADERS[name]
    files = b""
    matching = [f for f in FILES[name] if all(w in f[0].lower() for w in QUERY_WORDS)]
    if not matching:
        return
    for path, size, attrs in matching:
        files += b"\1" + pstr(path.encode()) + struct.pack("<Q", size) + pstr(b"") + struct.pack("<I", len(attrs))
        for k, v in attrs.items():
            files += struct.pack("<II", k, v)
    body = pstr(user) + struct.pack("<II", token, len(matching)) + files
    body += struct.pack("<BII", slot, speed, queue) + struct.pack("<II", 0, 0)
    s.sendall(msg(9, zlib.compress(body)))


def send_transfer_request(s, path):
    tok = next(tokens)
    pending[tok] = path
    s.sendall(msg(40, struct.pack("<II", 1, tok) + pstr(path) + struct.pack("<Q", SIZES[path])))
    log("TRANSFER REQUEST", path.decode(), "token", tok)


def serve_peer_messages(s):
    while True:
        n = struct.unpack("<I", read_exact(s, 4))[0]
        body = read_exact(s, n)
        code = struct.unpack_from("<I", body)[0]
        r = R(body[4:])
        if code == 43:
            path = r.s()
            behaviour = UPLOADERS[PATH_OWNER[path]][3]
            log("QUEUE UPLOAD", path.decode(), behaviour)
            if behaviour == "silent":
                pass
            elif behaviour == "deny":
                s.sendall(msg(50, pstr(path) + pstr(b"File not shared.")))
            elif behaviour == "queue":
                threading.Timer(6, send_transfer_request, (s, path)).start()
            else:
                send_transfer_request(s, path)
        elif code == 51:
            path = r.s()
            if UPLOADERS[PATH_OWNER[path]][3] != "silent":
                s.sendall(msg(44, pstr(path) + struct.pack("<I", 3)))
        elif code == 40:
            # Kiku is offering a file it shares, to someone who asked for it. We accept.
            direction, tok = r.u32(), r.u32()
            path = r.s()
            size = struct.unpack_from("<Q", r.b, r.p)[0]
            log("KIKU OFFERS", path.decode(), "size", size, "direction", direction)
            expect("the offer is an upload of what was asked for", direction == 1 and path == upload_wanted.get("path"))
            stranger_transfers[tok] = (path, size)
            s.sendall(msg(41, struct.pack("<I", tok) + b"\1"))
        elif code == 9:
            answer = R(zlib.decompress(r.b[r.p :]))
            who, tok = answer.s(), answer.u32()
            count = answer.u32()
            paths = []
            for _ in range(count):
                answer.u8()
                paths.append(answer.s().decode())
                answer.p += 8
                answer.s()
                skip = answer.u32()
                answer.p += skip * 8
            log("SEARCH ANSWER from", who.decode(), "token", tok, paths)
            expect("only the search that matched gets an answer", tok == 4242 and paths and all(p.startswith("Kiku\\") for p in paths))
        elif code == 46:
            log("KIKU REPORTS UPLOAD FAILED", r.s().decode())
        elif code == 41:
            tok = r.u32()
            allowed = r.u8()
            log("TRANSFER RESPONSE token", tok, "allowed", allowed)
            if allowed:
                path = pending.pop(tok)
                relay_token = next(tokens)
                file_relays[relay_token] = (tok, path)
                relay(PATH_OWNER[path].encode(), b"F", relay_token)
        else:
            log("peer got code", code)


def send_file(s, tok, path):
    s.sendall(struct.pack("<I", tok))
    offset = struct.unpack("<Q", read_exact(s, 8))[0]
    if b"Not Really Music" in path:
        data = b"MZ" + bytes(39_998)  # a program with a music file's name
    elif b"Sneaky" in path:
        data = b"ID3\x04\0\0\0\0\0\0" + bytes(39_990)  # looks like an MP3 until something actually reads it
    else:
        data = FLAC if path.lower().endswith(b".flac") else MP3
    log("FILE START", path.decode(), "offset", offset)
    flaky = UPLOADERS[PATH_OWNER[path]][3] == "flaky" and path not in flaked
    sent = offset
    while sent < len(data):
        if flaky and sent > len(data) * 0.4:
            flaked.add(path)
            log("DROPPING connection on purpose at", sent)
            s.close()
            return
        chunk = data[sent : sent + 32_000]
        s.sendall(chunk)
        sent += len(chunk)
        time.sleep(0.05)
    log("FILE SENT", path.decode(), sent)
    try:
        s.recv(1)  # the downloader closes first
    except OSError:
        pass


def serve_peer(s):
    n = struct.unpack("<I", read_exact(s, 4))[0]
    body = read_exact(s, n)
    r = R(body)
    code = r.u8()
    if code == 0:
        token = r.u32()
        if token in search_relays:
            search_reply(s, *search_relays.pop(token))
            time.sleep(1)
            s.close()
        elif token in file_relays:
            tok, path = file_relays.pop(token)
            send_file(s, tok, path)
        elif token in stranger_jobs:
            name, job = stranger_jobs.pop(token)
            log("KIKU DIALLED", name)
            job(s)
        else:
            log("unknown pierce token", token)
    elif code == 1:
        user, kind = r.s().decode(), r.s()
        log("PEER INIT from", user, kind)
        if kind == b"D":
            parent_session(s)
        elif kind == b"F":
            receive_upload(s, struct.unpack("<I", read_exact(s, 4))[0])
        else:
            serve_peer_messages(s)


def peer_main():
    srv = socket.socket()
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(("127.0.0.1", PEER_PORT))
    srv.listen(64)
    while True:
        s, _ = srv.accept()
        threading.Thread(target=guard, args=(serve_peer, s), daemon=True).start()


threading.Thread(target=peer_main, daemon=True).start()
log("fake network ready; device should reach it at", DEVICE_SEES_US_AS)
server_main()

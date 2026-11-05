"""Writes silent, tagged MP3s (with PNG cover art) for testing the player. Output dir is argv[1]."""
import os, struct, sys, zlib

OUT = sys.argv[1]
FRAME = bytes([0xFF, 0xFB, 0x90, 0x00]) + bytes(413)  # MPEG1 Layer III, 128 kbps, 44.1 kHz; all-zero side info decodes as silence
FRAME_SECONDS = 417 * 8 / 128000


def png(w, h, a, b):
    rows = bytearray()
    for y in range(h):
        rows.append(0)
        for x in range(w):
            t = (x + y) / (w + h - 2)
            rows += bytes(int(a[i] + (b[i] - a[i]) * t) for i in range(3))

    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data))

    return (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(bytes(rows)))
        + chunk(b"IEND", b"")
    )


def blobs(n):
    """A busy multi-colour cover, closer to real album art than a plain gradient."""
    spots = [(0.25, 0.3, 0.3, (240, 70, 170)), (0.75, 0.25, 0.28, (250, 190, 60)), (0.3, 0.8, 0.3, (60, 90, 230)), (0.8, 0.75, 0.25, (40, 210, 190))]
    rows = bytearray()
    for y in range(n):
        rows.append(0)
        for x in range(n):
            px = (30, 12, 60)
            for cx, cy, r, c in spots:
                if (x / n - cx) ** 2 + (y / n - cy) ** 2 < r * r:
                    px = c
            rows += bytes(px)

    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data))

    return (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", struct.pack(">IIBBBBB", n, n, 8, 2, 0, 0, 0))
        + chunk(b"IDAT", zlib.compress(bytes(rows)))
        + chunk(b"IEND", b"")
    )


def id3(title, artist, album, cover, genre=""):
    def frame(fid, data):
        return fid + struct.pack(">I", len(data)) + b"\0\0" + data

    body = b"".join(frame(f, b"\0" + v.encode("latin1")) for f, v in (
        (b"TIT2", title), (b"TPE1", artist), (b"TALB", album), *([(b"TCON", genre)] if genre else [])
    ))
    body += frame(b"APIC", b"\0image/png\0\x03\0" + cover)
    n = len(body)
    size = bytes([(n >> 21) & 127, (n >> 14) & 127, (n >> 7) & 127, n & 127])
    return b"ID3\x03\0\0" + size + body


def write(name, seconds, tag=b""):
    with open(os.path.join(OUT, name), "wb") as f:
        f.write(tag)
        f.write(FRAME * int(seconds / FRAME_SECONDS))


os.makedirs(OUT, exist_ok=True)
write("test1.mp3", 200, id3("Blinding Lights", "The Weeknd", "After Hours", png(512, 512, (200, 30, 40), (40, 5, 10)), "Synthwave"))
write("test2.mp3", 203, id3("Levitating", "Dua Lipa", "Future Nostalgia", blobs(512), "dance"))
write("test3.mp3", 167, id3("As It Was", "Harry Styles", "Harry's House", png(512, 512, (40, 120, 230), (10, 30, 80))))
write("Zzz No Such Track Anywhere.mp3", 30)  # no tags and no cover: placeholder art and "no lyrics" state
print(sorted(os.listdir(OUT)))

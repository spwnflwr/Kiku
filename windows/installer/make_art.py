"""Draws the installer's background in Kiku's black and white: background.bmp. Run from this folder with python -I."""
import struct

# The mark's bars on the 1024 grid of docs/logo.svg, as in make_icon.py: centre lines, 52 wide.
BARS = [(512, 202, 512, 822), (392, 307, 392, 468), (392, 556, 392, 717), (632, 307, 632, 468), (632, 556, 632, 717),
        (316, 512, 468, 512), (556, 512, 708, 512), (272, 387, 272, 637), (752, 387, 752, 637)]
HALF = 26
WIDTH, HEIGHT = 740, 500  # the installer's 370 x 250 dialog units, at two pixels each
BG = (13, 13, 15)
GLOW = (38, 38, 43)
MARK = (46, 44, 96)  # left, top, size of the mark in pixels
WATERMARK = (420, 120, 360)


def inside_mark(x, y):
    for x0, y0, x1, y1 in BARS:
        if x0 - HALF <= x <= x1 + HALF and y0 <= y <= y1 if x0 == x1 else x0 <= x <= x1 and y0 - HALF <= y <= y1 + HALF:
            return True
    return False


def coverage(px, py, left, top, size, samples=3):
    """How much of pixel (px, py) the mark covers, drawn at [left, top] and [size] pixels wide."""
    if not (left - 1 <= px <= left + size + 1 and top - 1 <= py <= top + size + 1):
        return 0.0
    hits = 0
    for sy in range(samples):
        for sx in range(samples):
            x = (px + (sx + 0.5) / samples - left) * 1024 / size
            y = (py + (sy + 0.5) / samples - top) * 1024 / size
            hits += inside_mark(x, y)
    return hits / (samples * samples)


def mix(a, b, t):
    return tuple(a[i] + (b[i] - a[i]) * t for i in range(3))


rows = []
for py in range(HEIGHT):
    row = bytearray()
    for px in range(WIDTH):
        # A soft light from the top left, fading into Kiku's black.
        distance = (((px - 90) / 760) ** 2 + ((py - 40) / 520) ** 2) ** 0.5
        light = max(0.0, 1.0 - distance)
        color = mix(BG, GLOW, light * light * (3 - 2 * light))
        color = mix(color, (255, 255, 255), 0.05 * coverage(px, py, *WATERMARK))
        color = mix(color, (255, 255, 255), coverage(px, py, *MARK))
        row += bytes(round(c) for c in reversed(color))  # BMP stores blue, green, red
    rows.append(bytes(row))

def bmp(name, width, rows):
    """A 24-bit BMP: rows bottom first, each padded to four bytes."""
    pad = b"\0" * (-width * 3 % 4)
    pixels = b"".join(row + pad for row in reversed(rows))
    header = struct.pack("<2sIHHI", b"BM", 54 + len(pixels), 0, 0, 54)
    info = struct.pack("<IiiHHIIiiII", 40, width, len(rows), 1, 24, 0, len(pixels), 2835, 2835, 0, 0)
    open(name, "wb").write(header + info + pixels)
    print(name, width, "x", len(rows))


bmp("background.bmp", WIDTH, rows)


def picture(width, height, shade):
    """Rows of pixels from shade(x, y) -> (r, g, b)."""
    return [bytes(round(c) for x in range(width) for c in reversed(shade(x, y))) for y in range(height)]


# Windows' own folder browser, cancel and error dialogs keep their usual light look, with Kiku's mark in place of
# WiX's: a banner along the top, and a picture down the left of the error screens.
INK = (13, 13, 15)
bmp("banner.bmp", 493, picture(493, 58, lambda x, y: mix((255, 255, 255), INK, coverage(x, y, 445, 11, 36))))
bmp("side.bmp", 493, picture(493, 312, lambda x, y: mix(INK, (255, 255, 255), coverage(x, y, 46, 112, 72)) if x < 164 else (255, 255, 255)))


def icon(name, size, inside):
    """A one-picture .ico holding a PNG, black on transparent, drawn by inside(x, y) on a 0..1 grid."""
    import zlib
    raw = bytearray()
    for y in range(size):
        raw.append(0)
        for x in range(size):
            hits = sum(inside((x + (sx + 0.5) / 4) / size, (y + (sy + 0.5) / 4) / size) for sx in range(4) for sy in range(4))
            raw += bytes([INK[0], INK[1], INK[2], round(255 * hits / 16)])

    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data))
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b"")
    open(name, "wb").write(struct.pack("<HHH", 0, 1, 1) + struct.pack("<BBBBHHII", size, size, 0, 0, 1, 32, len(png), 22) + png)
    print(name, size)


# The folder browser's two buttons: up a folder, and a new folder.
icon("up.ico", 16, lambda x, y: (0.44 <= x <= 0.56 and 0.3 <= y <= 0.85) or (abs(x - 0.5) <= 0.06 + (y - 0.15) * 0.75 and 0.15 <= y <= 0.5 and abs(x - 0.5) >= (y - 0.15) * 0.75 - 0.06))
icon("new.ico", 16, lambda x, y: (0.44 <= x <= 0.56 and 0.15 <= y <= 0.85) or (0.44 <= y <= 0.56 and 0.15 <= x <= 0.85))

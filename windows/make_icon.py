"""Draws Kiku's mark as the Windows icon: src/main/resources/kiku.png and kiku.ico. Run from this folder with python -I."""
import struct, zlib

# The mark's bars on the 1024 grid of docs/logo.svg, as in Logo.kt: centre lines, 52 wide.
BARS = [(512, 202, 512, 822), (392, 307, 392, 468), (392, 556, 392, 717), (632, 307, 632, 468), (632, 556, 632, 717),
        (316, 512, 468, 512), (556, 512, 708, 512), (272, 387, 272, 637), (752, 387, 752, 637)]
HALF = 26
BG = (13, 13, 15)


def inside_mark(x, y):
    for x0, y0, x1, y1 in BARS:
        if x0 - HALF <= x <= x1 + HALF and y0 <= y <= y1 if x0 == x1 else x0 <= x <= x1 and y0 - HALF <= y <= y1 + HALF:
            return True
    return False


def inside_square(x, y, radius=180):
    cx, cy = min(max(x, radius), 1024 - radius), min(max(y, radius), 1024 - radius)
    return (x - cx) ** 2 + (y - cy) ** 2 <= radius ** 2


def render(size, samples=4):
    rows = bytearray()
    scale = 1024 / size
    # The mark sits a little smaller than the tile, centred.
    shrink = 0.92
    shift = 512 * (1 - shrink)
    for py in range(size):
        rows.append(0)
        for px in range(size):
            square = mark = 0
            for sy in range(samples):
                for sx in range(samples):
                    x = (px + (sx + 0.5) / samples) * scale
                    y = (py + (sy + 0.5) / samples) * scale
                    if inside_square(x, y):
                        square += 1
                        if inside_mark((x - shift) / shrink, (y - shift) / shrink):
                            mark += 1
            n = samples * samples
            alpha = square / n
            white = mark / max(square, 1)
            rgb = [round(BG[i] + (255 - BG[i]) * white) for i in range(3)]
            rows += bytes(rgb + [round(255 * alpha)])
    return png(size, size, bytes(rows))


def png(w, h, raw):
    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data))
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")


images = {size: render(size) for size in (256, 64, 48, 32, 16)}
open("src/main/resources/kiku.png", "wb").write(images[256])
# An .ico can hold PNGs directly; 256 is written as 0 in its one-byte size fields.
header = struct.pack("<HHH", 0, 1, len(images))
offset = 6 + 16 * len(images)
entries, blobs = b"", b""
for size, data in images.items():
    entries += struct.pack("<BBBBHHII", size % 256, size % 256, 0, 0, 1, 32, len(data), offset + len(blobs))
    blobs += data
open("kiku.ico", "wb").write(header + entries + blobs)
print("icon sizes", list(images))

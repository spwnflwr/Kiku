"""Writes a real FLAC from a WAV's samples, by hand: verbatim frames need no encoder, and a real decoder must still play it. argv: in.wav out.flac"""
import struct, sys, wave

with wave.open(sys.argv[1]) as w:
    rate, pcm = w.getframerate(), w.readframes(w.getnframes())
BLOCK = 4096
samples = struct.unpack("<%dh" % (len(pcm) // 2), pcm)
frames_total = (len(samples) // 2) // BLOCK


def table(poly, width):
    top, mask, out = 1 << (width - 1), (1 << width) - 1, []
    for i in range(256):
        c = i << (width - 8)
        for _ in range(8):
            c = ((c << 1) ^ poly) & mask if c & top else (c << 1) & mask
        out.append(c)
    return out


T8, T16 = table(0x07, 8), table(0x8005, 16)


def crc8(data):
    c = 0
    for b in data:
        c = T8[c ^ b]
    return c


def crc16(data):
    c = 0
    for b in data:
        c = ((c << 8) ^ T16[(c >> 8) ^ b]) & 0xFFFF
    return c


def utf8_number(n):
    if n < 0x80:
        return bytes([n])
    if n < 0x800:
        return bytes([0xC0 | n >> 6, 0x80 | n & 63])
    return bytes([0xE0 | n >> 12, 0x80 | (n >> 6) & 63, 0x80 | n & 63])


info = struct.pack(">HH", BLOCK, BLOCK) + bytes(6)
info += struct.pack(">Q", rate << 44 | 1 << 41 | 15 << 36 | frames_total * BLOCK) + bytes(16)
comments = [b"TITLE=Lossless Check", b"ARTIST=Kiku Test", b"ALBUM=Lossless"]
vorbis = struct.pack("<I", 4) + b"kiku" + struct.pack("<I", len(comments))
for c in comments:
    vorbis += struct.pack("<I", len(c)) + c
out = bytearray(b"fLaC")
out += bytes([0]) + len(info).to_bytes(3, "big") + info
out += bytes([0x84]) + len(vorbis).to_bytes(3, "big") + vorbis
for n in range(frames_total):
    head = bytes([0xFF, 0xF8, 0xC9, 0x18]) + utf8_number(n)
    head += bytes([crc8(head)])
    start = n * BLOCK * 2
    chunk = samples[start : start + BLOCK * 2]
    frame = bytearray(head)
    for ch in (0, 1):
        frame.append(0x02)  # verbatim subframe
        frame += struct.pack(">%dh" % BLOCK, *chunk[ch::2])
    frame += crc16(frame).to_bytes(2, "big")
    out += frame
open(sys.argv[2], "wb").write(out)
print("flac bytes", len(out), "frames", frames_total)

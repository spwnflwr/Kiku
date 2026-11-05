"""A loud 60-second WAV with a kick drum, a bass line and a treble sweep, so the visualizers have something to show. argv[1]: output file."""
import math, struct, sys, wave

RATE = 22050
SECONDS = 60
with wave.open(sys.argv[1], "wb") as w:
    w.setnchannels(1)
    w.setsampwidth(2)
    w.setframerate(RATE)
    frames = bytearray()
    for n in range(RATE * SECONDS):
        t = n / RATE
        beat = t % 0.5
        kick = math.exp(-beat * 18) * math.sin(2 * math.pi * 70 * beat)
        bass = 0.25 * math.sin(2 * math.pi * (55 if int(t) % 2 else 82) * t)
        sweep_hz = 300 + 6000 * (t % 4) / 4
        sweep = 0.18 * math.sin(2 * math.pi * sweep_hz * (t % 4))
        hat = 0.08 * math.sin(2 * math.pi * 7000 * t) * math.exp(-((t + 0.25) % 0.5) * 40)
        frames += struct.pack("<h", int(max(-1, min(1, 0.6 * kick + bass + sweep + hat)) * 32000))
    w.writeframes(bytes(frames))

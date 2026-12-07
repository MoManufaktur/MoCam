"""Bausteine für die Looks: Partikel-Atlas (Blätter, Blüten) und Geräusche (Projektor, Bandrauschen).
Aufruf: python3 tools/look_assets.py <pfad-zu-noto-emoji>"""
import os, sys, wave
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'main', 'assets')
noto = sys.argv[1] if len(sys.argv) > 1 else '/tmp/noto'
os.makedirs(os.path.join(ROOT, 'looks'), exist_ok=True)
os.makedirs(os.path.join(ROOT, 'sfx'), exist_ok=True)

# Atlas 8 × 128 px: 0 Ahornblatt, 1 Herbstblatt, 2 Kirschblüte, 3 Blütenblatt (gezeichnet), 4 Blatt im Wind, 5 Luftblase
S = 128
atlas = Image.new('RGBA', (S * 8, S), (0, 0, 0, 0))
for i, c in enumerate(['1f341', '1f342', '1f338']):
    im = Image.open(f'{noto}/3D/png/512/emoji_u{c}.png').convert('RGBA').resize((S - 8, S - 8), Image.LANCZOS)
    atlas.alpha_composite(im, (i * S + 4, 4))
petal = Image.new('RGBA', (S * 4, S * 4), (0, 0, 0, 0))
d = ImageDraw.Draw(petal)
d.ellipse((S * 1.1, S * 0.4, S * 2.9, S * 3.6), fill=(255, 183, 206, 255))
d.ellipse((S * 1.5, S * 0.9, S * 2.4, S * 2.6), fill=(255, 214, 228, 255))
d.polygon([(S * 2, S * 0.3), (S * 1.75, S * 0.7), (S * 2.25, S * 0.7)], fill=(0, 0, 0, 0))
petal = petal.filter(ImageFilter.GaussianBlur(3)).resize((S, S), Image.LANCZOS)
atlas.alpha_composite(petal, (3 * S, 0))
for i, c in [(4, '1f343'), (5, '1fae7')]:
    im = Image.open(f'{noto}/3D/png/512/emoji_u{c}.png').convert('RGBA').resize((S - 8, S - 8), Image.LANCZOS)
    atlas.alpha_composite(im, (i * S + 4, 4))
atlas.save(os.path.join(ROOT, 'looks', 'particles.png'), optimize=True)

SR = 48000
def save(name, x):
    x = np.clip(x, -1, 1)
    st = np.stack([x, np.roll(x, 37)], axis=1)
    with wave.open(os.path.join(ROOT, 'sfx', name), 'wb') as w:
        w.setnchannels(2); w.setsampwidth(2); w.setframerate(SR)
        w.writeframes((st * 32767).astype('<i2').tobytes())

rng = np.random.default_rng(7)
T = 4.0; n = int(SR * T); t = np.arange(n) / SR

# Projektor: 24 Klicks pro Sekunde, mechanisches Surren, leichtes Brummen
proj = np.zeros(n)
click = rng.standard_normal(int(SR * 0.004)) * np.exp(-np.linspace(0, 6, int(SR * 0.004)))
for k in range(int(24 * T)):
    i = int(k * SR / 24)
    amp = 0.55 + 0.15 * rng.random()
    proj[i:i + len(click)] += click[:max(0, min(len(click), n - i))] * amp
noise = rng.standard_normal(n)
whir = np.convolve(noise, np.ones(20) / 20, mode='same') - np.convolve(noise, np.ones(160) / 160, mode='same')
whir *= 0.35 * (0.6 + 0.4 * np.sin(2 * np.pi * 24 * t) ** 2)
hum = 0.04 * np.sin(2 * np.pi * 50 * t) + 0.02 * np.sin(2 * np.pi * 100 * t)
proj = (proj * 0.5 + whir + hum)
proj *= 0.5 / np.max(np.abs(proj))
save('projector.wav', proj)

# Bandrauschen (VHS / Röhren-TV): gefiltertes Rauschen + Brummen + leises Knistern
hiss = rng.standard_normal(n)
hiss = hiss - np.convolve(hiss, np.ones(6) / 6, mode='same')
hiss *= 0.18
hiss += 0.03 * np.sin(2 * np.pi * 60 * t)
for i in rng.integers(0, n - 200, 18):
    hiss[i:i + 120] += rng.standard_normal(120) * 0.25 * np.exp(-np.linspace(0, 5, 120))
hiss *= 0.35 / np.max(np.abs(hiss))
save('tape.wav', hiss)
print('ok')

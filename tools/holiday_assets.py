"""Feiertags-Bausteine für MoCam: Gesichts-Objekte (gezeichnet), Emoji-Auswahl, Partikel-Atlas, Deko-Emojis, Schriften.
Aufruf: python3 tools/holiday_assets.py <noto-emoji-pfad> <google-fonts-pfad>"""
import subprocess, os, sys, shutil
from PIL import Image
ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'app', 'src', 'main', 'assets')
OUT = os.path.join(ROOT, 'face', 'drawn'); os.makedirs(OUT, exist_ok=True)
NOTO = sys.argv[1] if len(sys.argv) > 1 else '/tmp/noto'
GF = sys.argv[2] if len(sys.argv) > 2 else '/tmp/gf'

G='''<defs>
<linearGradient id="gold" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff1a8"/><stop offset=".5" stop-color="#f5c033"/><stop offset="1" stop-color="#b9781b"/></linearGradient>
<linearGradient id="red" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ff4b4b"/><stop offset="1" stop-color="#a50e1c"/></linearGradient>
<linearGradient id="pink" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ffb3cf"/><stop offset="1" stop-color="#e9608f"/></linearGradient>
<linearGradient id="brown" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#9b6b3f"/><stop offset="1" stop-color="#5b3a1e"/></linearGradient>
<linearGradient id="purple" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#6b3fa0"/><stop offset="1" stop-color="#2b1446"/></linearGradient>
<linearGradient id="blk" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#3b3b3f"/><stop offset="1" stop-color="#0d0d10"/></linearGradient>
<radialGradient id="white" cx=".4" cy=".35" r=".8"><stop offset="0" stop-color="#ffffff"/><stop offset="1" stop-color="#d9dde3"/></radialGradient>
<linearGradient id="teal" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#2ad1c9"/><stop offset="1" stop-color="#1b6fa8"/></linearGradient>
</defs>'''
HL='fill="#fff" fill-opacity=".3"'
def svg(n,w,h,b):
    p=f'/tmp/{n}.svg'; open(p,'w').write(f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">{G}{b}</svg>')
    subprocess.run(['rsvg-convert','-w',str(w),'-h',str(h),p,'-o',f'{OUT}/{n}.png'],check=True)

# Partyhut – Unterkante (0.5, 0.95)
svg('partyhat',360,460,'''<path d="M180 40 L330 430 Q180 470 30 430Z" fill="url(#teal)" stroke="#124a6e" stroke-width="6"/>
<path d="M120 196 L240 196 L262 254 L98 254Z" fill="#ffd34d"/><path d="M78 306 L282 306 L304 364 L56 364Z" fill="#ff5c8a"/>
<circle cx="140" cy="150" r="9" fill="#fff"/><circle cx="215" cy="290" r="9" fill="#fff"/><circle cx="130" cy="400" r="9" fill="#fff"/><circle cx="250" cy="405" r="9" fill="#fff"/>
<circle cx="180" cy="38" r="34" fill="#ff5c8a"/><circle cx="168" cy="26" r="10" fill="#fff" fill-opacity=".6"/>''')
# Silvesterbrille 2027 – Mitte der Gläser (0.5, 0.62)
svg('nyglasses',560,300,'''
<g fill="none" stroke="url(#gold)" stroke-width="22"><circle cx="160" cy="190" r="82"/><circle cx="400" cy="190" r="82"/></g>
<path d="M242 180 Q280 160 318 180" stroke="url(#gold)" stroke-width="16" fill="none"/>
<circle cx="160" cy="190" r="70" fill="#20140a" fill-opacity=".55"/><circle cx="400" cy="190" r="70" fill="#20140a" fill-opacity=".55"/>
<path d="M110 150 Q140 128 170 132 L120 230 Q100 200 110 150Z" fill="#fff" fill-opacity=".35"/><path d="M350 150 Q380 128 410 132 L360 230 Q340 200 350 150Z" fill="#fff" fill-opacity=".35"/>
<g fill="#fff8c0"><path d="M60 40 l8 20 20 8 -20 8 -8 20 -8 -20 -20 -8 20 -8z"/><path d="M500 30 l6 15 15 6 -15 6 -6 15 -6 -15 -15 -6 15 -6z"/></g>''')
# Tröte – Mundstück links (0.08, 0.5)
svg('partyhorn',520,160,'''<rect x="10" y="62" width="60" height="36" rx="12" fill="#ffd34d" stroke="#b98a00" stroke-width="4"/>
<path d="M66 60 L470 18 Q510 80 470 142 L66 100Z" fill="url(#red)" stroke="#7a0616" stroke-width="5"/>
<path d="M150 52 L170 50 L170 110 L150 108Z M260 41 L280 39 L280 121 L260 119Z M370 30 L390 28 L390 132 L370 130Z" fill="#fff" fill-opacity=".85"/>
<g fill="#ffd34d"><circle cx="495" cy="20" r="8"/><circle cx="508" cy="60" r="6"/><circle cx="500" cy="138" r="7"/></g>''')
# Weihnachtsmütze – Unterkante Rand (0.5, 0.88)
svg('santahat',520,440,'''<path d="M70 360 Q90 140 250 70 Q380 30 460 170 Q470 220 440 250 Q420 150 330 140 Q420 230 450 360Z" fill="url(#red)"/>
<path d="M150 150 Q200 100 260 90 Q170 200 160 340 L120 340Z" fill="#fff" fill-opacity=".14"/>
<circle cx="448" cy="262" r="48" fill="url(#white)"/>
<rect x="40" y="335" width="440" height="86" rx="43" fill="url(#white)"/>''')
# Rentiergeweih – Haarreif unten (0.5, 0.92)
antler='M0 0 C-10 -60 -40 -110 -30 -170 M-14 -70 C-40 -80 -60 -100 -70 -130 M-24 -120 C-5 -140 5 -150 10 -180'
svg('antlers',600,360,f'''<path d="M60 330 Q300 220 540 330" stroke="#3b2414" stroke-width="16" fill="none"/>
<g transform="translate(160 290)" stroke="url(#brown)" stroke-width="26" stroke-linecap="round" fill="none"><path d="{antler}"/></g>
<g transform="translate(440 290) scale(-1 1)" stroke="url(#brown)" stroke-width="26" stroke-linecap="round" fill="none"><path d="{antler}"/></g>
<g fill="#5a2d0c"><ellipse cx="120" cy="300" rx="34" ry="18" transform="rotate(-30 120 300)"/><ellipse cx="480" cy="300" rx="34" ry="18" transform="rotate(30 480 300)"/></g>''')
# Nikolaus-Mitra – Unterkante (0.5, 0.95)
svg('mitre',400,520,'''<path d="M60 490 L50 200 Q110 90 200 20 Q290 90 350 200 L340 490Z" fill="url(#red)" stroke="url(#gold)" stroke-width="14"/>
<path d="M200 20 L200 490" stroke="url(#gold)" stroke-width="18"/>
<path d="M150 230 H250 M200 180 V300" stroke="url(#gold)" stroke-width="22" stroke-linecap="round"/>
<rect x="50" y="430" width="300" height="64" fill="url(#gold)"/>
<g fill="#fff6c4"><circle cx="110" cy="462" r="9"/><circle cx="200" cy="462" r="9"/><circle cx="290" cy="462" r="9"/></g>''')
# Rauschebart – Mund-Loch (0.5, 0.26)
svg('whitebeard',520,560,'''<path fill-rule="evenodd" d="M20 30 Q10 260 90 420 Q170 560 260 552 Q350 560 430 420 Q510 260 500 30 Q470 110 420 130 Q380 100 330 92 Q260 74 190 92 Q140 100 100 130 Q50 110 20 30Z M196 140 Q260 118 324 140 Q330 184 260 200 Q190 184 196 140Z" fill="url(#white)" stroke="#c6ccd5" stroke-width="5"/>
<g fill="none" stroke="#d3d8df" stroke-width="5"><path d="M120 230 Q140 330 130 430"/><path d="M200 250 Q205 380 200 500"/><path d="M320 250 Q315 380 320 500"/><path d="M400 230 Q380 330 390 430"/></g>
<path d="M130 112 Q190 70 260 96 Q330 70 390 112 Q420 140 450 120 Q430 160 380 150 Q320 140 260 120 Q200 140 140 150 Q90 160 70 120 Q100 140 130 112Z" fill="url(#white)" stroke="#c6ccd5" stroke-width="5"/>''')
# Hasenohren – Haarreif (0.5, 0.94)
ear='M0 0 C-60 -120 -50 -330 10 -360 C70 -330 70 -120 30 0Z'
svg('bunnyears',520,420,f'''<path d="M40 400 Q260 300 480 400" stroke="#f1f1f1" stroke-width="20" fill="none"/>
<g transform="translate(170 380) rotate(-12)"><path d="{ear}" fill="url(#white)" stroke="#c9ced6" stroke-width="5"/><path d="M5 -40 C-30 -130 -25 -290 12 -320 C45 -290 48 -130 25 -40Z" fill="url(#pink)"/></g>
<g transform="translate(330 380) rotate(12)"><path d="{ear}" fill="url(#white)" stroke="#c9ced6" stroke-width="5"/><path d="M5 -40 C-30 -130 -25 -290 12 -320 C45 -290 48 -130 25 -40Z" fill="url(#pink)"/></g>''')
# Hasennase + Schnurrhaare + Zähne – Nasenspitze (0.5, 0.35)
svg('bunnynose',420,240,'''<g stroke="#333" stroke-width="5" stroke-linecap="round"><path d="M170 90 L20 60 M170 105 L15 110 M170 120 L25 160 M250 90 L400 60 M250 105 L405 110 M250 120 L395 160"/></g>
<path d="M210 70 Q250 70 255 95 Q245 125 210 128 Q175 125 165 95 Q170 70 210 70Z" fill="url(#pink)" stroke="#b04070" stroke-width="4"/>
<path d="M210 128 V160" stroke="#b04070" stroke-width="5"/>
<rect x="186" y="160" width="22" height="46" rx="5" fill="#fff" stroke="#999" stroke-width="3"/><rect x="212" y="160" width="22" height="46" rx="5" fill="#fff" stroke="#999" stroke-width="3"/>''')
# Hexenhut – Krempe (0.5, 0.86)
svg('witchhat',600,520,'''<path d="M170 430 L270 120 Q300 40 380 20 Q330 90 360 160 L430 430Z" fill="url(#purple)"/>
<path d="M190 380 Q300 400 412 380 L424 425 Q300 445 178 425Z" fill="#f28c1e"/><rect x="275" y="378" width="50" height="50" rx="6" fill="none" stroke="url(#gold)" stroke-width="9"/>
<ellipse cx="300" cy="445" rx="290" ry="60" fill="url(#purple)"/>
<path d="M260 140 Q280 110 300 100 L250 340 L230 340Z" fill="#fff" fill-opacity=".12"/>''')
# Vampirzähne – Mund (0.5, 0.4)
svg('vampire',360,160,'''<path d="M20 40 Q180 0 340 40 Q330 70 300 72 Q180 60 60 72 Q30 70 20 40Z" fill="#b3122a"/>
<path d="M70 66 L110 66 L92 140Z M250 66 L290 66 L268 140Z" fill="#fffaf0" stroke="#c9c0b0" stroke-width="3"/>
<path d="M110 66 H250 L246 84 H114Z" fill="#fffaf0" stroke="#c9c0b0" stroke-width="3"/>''')
# Teufelshörner – Haarreif (0.5, 0.92)
horn='M0 0 C-20 -60 -10 -130 50 -170 C20 -110 40 -50 50 0Z'
svg('devilhorns',520,260,f'''<path d="M40 240 Q260 150 480 240" stroke="#2a0a0a" stroke-width="14" fill="none"/>
<g transform="translate(120 215)"><path d="{horn}" fill="url(#red)" stroke="#5a0610" stroke-width="5"/></g>
<g transform="translate(400 215) scale(-1 1)"><path d="{horn}" fill="url(#red)" stroke="#5a0610" stroke-width="5"/></g>''')
# Herzchen-Haarreif – Reif (0.5, 0.95)
hrt='M0 -10 C-12 -32 -48 -28 -48 -2 C-48 22 -18 38 0 56 C18 38 48 22 48 -2 C48 -28 12 -32 0 -10Z'
svg('heartbopper',520,360,f'''<path d="M40 340 Q260 230 480 340" stroke="#e9608f" stroke-width="16" fill="none"/>
<path d="M170 290 Q150 200 160 120 M350 290 Q370 200 360 120" stroke="#444" stroke-width="6" fill="none"/>
<g transform="translate(160 90)"><path d="{hrt}" fill="url(#red)" stroke="#7a0616" stroke-width="5"/><ellipse cx="-22" cy="-6" rx="10" ry="6" fill="#fff" fill-opacity=".6"/></g>
<g transform="translate(360 90)"><path d="{hrt}" fill="url(#red)" stroke="#7a0616" stroke-width="5"/><ellipse cx="-22" cy="-6" rx="10" ry="6" fill="#fff" fill-opacity=".6"/></g>''')
# Venezianische Maske – Mitte (0.5, 0.5)
svg('venetian',560,260,'''<path fill-rule="evenodd" d="M20 90 Q120 10 280 70 Q440 10 540 90 Q530 200 420 220 Q330 230 280 170 Q230 230 140 220 Q30 200 20 90Z M90 120 Q150 70 230 115 Q190 170 120 160 Q90 150 90 120Z M470 120 Q410 70 330 115 Q370 170 440 160 Q470 150 470 120Z" fill="url(#purple)" stroke="url(#gold)" stroke-width="8"/>
<g fill="url(#gold)"><circle cx="280" cy="110" r="14"/><circle cx="60" cy="100" r="8"/><circle cx="500" cy="100" r="8"/></g>
<path d="M500 60 Q560 -10 540 -40 M520 70 Q600 20 590 -10" stroke="#e0b0ff" stroke-width="10" fill="none"/>''')

def emoji(c, size, dst):
    Image.open(f'{NOTO}/3D/png/512/emoji_u{c}.png').convert('RGBA').resize((size, size), Image.LANCZOS).save(dst, optimize=True)

# Emojis für die Gesichts-Gruppe „Feiertage“
for c in "1f389 1f388 1f382 1f381 1f942 1f384 1f514 2744 1f385 1f98c 1f423 1f95a 1f430 1f498 1f383 1f987 1f47b 1f3ad 1fa85 1f973".split():
    emoji(c, 256, os.path.join(ROOT, 'face', 'emoji', f'{c}.png'))

# Partikel-Atlas für Feiertags-Looks: 16 × 128 px
ATL = "2728 1f388 1f338 1f337 2764 1f496 1f498 1f987 1f31f 1f340 2618 1f339 1f3ee 1f36c 2744 1f389".split()
S = 128
atlas = Image.new('RGBA', (S * 16, S), (0, 0, 0, 0))
for i, c in enumerate(ATL):
    im = Image.open(f'{NOTO}/3D/png/512/emoji_u{c}.png').convert('RGBA').resize((S - 8, S - 8), Image.LANCZOS)
    atlas.alpha_composite(im, (i * S + 4, 4))
os.makedirs(os.path.join(ROOT, 'looks', 'deco'), exist_ok=True)
atlas.save(os.path.join(ROOT, 'looks', 'holiday.png'), optimize=True)

# Deko-Emojis für den Bildrand
for c in "1f337 1f95a 1f423 1f384 1f36c 1f36a 1f381 1f383 1f47b 1f3ad 1f490 1f3c6 1f37b 1f3ee 1f56f 1f48d 1f308 1f340 1f332 1f388".split():
    emoji(c, 256, os.path.join(ROOT, 'looks', 'deco', f'{c}.png'))

# Schriften (SIL Open Font License)
fd = os.path.join(ROOT, 'fonts'); os.makedirs(fd, exist_ok=True)
for name, f in [('pacifico', 'Pacifico-Regular.ttf'), ('lobster', 'Lobster-Regular.ttf'), ('creepster', 'Creepster-Regular.ttf')]:
    shutil.copy(f'{GF}/ofl/{name}/{f}', os.path.join(fd, f))
    shutil.copy(f'{GF}/ofl/{name}/OFL.txt', os.path.join(fd, f'OFL-{name}.txt'))
print('ok')

"""Erzeugt die Gesichts-Objekte für MoCam (eigene Zeichnungen, frei nutzbar) und kopiert die Noto-Emojis.
Aufruf: python3 tools/face_assets.py <pfad-zu-noto-emoji>
"""
import os, subprocess, sys, shutil
from PIL import Image

OUT = os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'main', 'assets', 'face')
DRAWN = os.path.join(OUT, 'drawn'); EMOJI = os.path.join(OUT, 'emoji')
os.makedirs(DRAWN, exist_ok=True); os.makedirs(EMOJI, exist_ok=True)

def svg(name, w, h, body):
    s = f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{h}" viewBox="0 0 {w} {h}">{body}</svg>'
    p = f'/tmp/{name}.svg'; open(p, 'w').write(s)
    subprocess.run(['rsvg-convert', '-w', str(w), '-h', str(h), p, '-o', os.path.join(DRAWN, name + '.png')], check=True)

G = '''<defs>
<linearGradient id="dark" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#3a4250"/><stop offset="1" stop-color="#05070a"/></linearGradient>
<linearGradient id="avi" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#5b4a2e" stop-opacity=".95"/><stop offset="1" stop-color="#1d2a22" stop-opacity=".9"/></linearGradient>
<linearGradient id="gold" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ffe38a"/><stop offset=".5" stop-color="#f2b632"/><stop offset="1" stop-color="#b9781b"/></linearGradient>
<linearGradient id="red" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ff5a6e"/><stop offset="1" stop-color="#b3112a"/></linearGradient>
<linearGradient id="yel" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#ffe14d"/><stop offset="1" stop-color="#e6a300"/></linearGradient>
<linearGradient id="blk" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#3b3b3f"/><stop offset="1" stop-color="#0d0d10"/></linearGradient>
<linearGradient id="felt" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#8a6a4a"/><stop offset="1" stop-color="#4b3624"/></linearGradient>
<linearGradient id="cap" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#3e7bd6"/><stop offset="1" stop-color="#1c4a96"/></linearGradient>
<linearGradient id="hair" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#6b4528"/><stop offset="1" stop-color="#3a2414"/></linearGradient>
<radialGradient id="nose" cx=".38" cy=".35" r=".7"><stop offset="0" stop-color="#ff8a8a"/><stop offset=".35" stop-color="#e8162c"/><stop offset="1" stop-color="#8e0414"/></radialGradient>
</defs>'''
HL = 'fill="#fff" fill-opacity=".28"'

# Sonnenbrille (Wayfarer) – Drehpunkt Mitte der Gläser (0.5, 0.45)
svg('sunglasses', 512, 200, G + '''
<path d="M14 52 Q256 34 498 52 L498 70 Q256 54 14 70Z" fill="url(#blk)"/>
<path d="M30 60 H228 Q236 60 232 76 L214 150 Q208 172 186 172 H70 Q48 172 42 150 L26 76 Q22 60 30 60Z" fill="url(#blk)"/>
<path d="M282 60 H480 Q490 60 486 76 L470 150 Q464 172 442 172 H326 Q304 172 298 150 L280 76 Q276 60 282 60Z" fill="url(#blk)"/>
<path d="M48 74 H214 L200 146 Q196 158 182 158 H76 Q62 158 58 146Z" fill="url(#dark)"/>
<path d="M298 74 H464 L452 146 Q448 158 434 158 H328 Q314 158 310 146Z" fill="url(#dark)"/>
<path d="M60 80 H120 L84 150 H72Z" ''' + HL + '''/><path d="M310 80 H370 L334 150 H322Z" ''' + HL + '''/>
<path d="M228 70 Q256 58 284 70 L282 84 Q256 74 230 84Z" fill="url(#blk)"/>''')

# Pilotenbrille – Gold, Tropfenform (0.5, 0.42)
svg('aviator', 512, 220, G + '''
<path d="M40 58 Q256 30 472 58" stroke="url(#gold)" stroke-width="9" fill="none"/>
<path d="M214 64 Q256 52 298 64" stroke="url(#gold)" stroke-width="8" fill="none"/>
<path d="M44 60 Q140 44 226 64 Q236 120 200 168 Q168 204 116 196 Q56 186 44 120Z" fill="url(#avi)" stroke="url(#gold)" stroke-width="9"/>
<path d="M468 60 Q372 44 286 64 Q276 120 312 168 Q344 204 396 196 Q456 186 468 120Z" fill="url(#avi)" stroke="url(#gold)" stroke-width="9"/>
<path d="M64 76 Q110 66 150 72 L84 176 Q58 150 60 110Z" ''' + HL + '''/><path d="M306 76 Q352 66 392 72 L326 176 Q300 150 302 110Z" ''' + HL + '''/>''')

# Nerd-Brille – dicker Rahmen, klare Gläser (0.5, 0.5)
svg('nerd', 512, 190, G + '''
<rect x="22" y="40" width="208" height="128" rx="26" fill="#bfe3ff" fill-opacity=".18" stroke="#111" stroke-width="22"/>
<rect x="282" y="40" width="208" height="128" rx="26" fill="#bfe3ff" fill-opacity=".18" stroke="#111" stroke-width="22"/>
<path d="M230 84 Q256 64 282 84" stroke="#111" stroke-width="20" fill="none"/>
<path d="M4 64 H22 M490 64 H508" stroke="#111" stroke-width="18"/>
<path d="M50 62 L92 62 L60 140 L46 140Z" fill="#fff" fill-opacity=".35"/><path d="M310 62 L352 62 L320 140 L306 140Z" fill="#fff" fill-opacity=".35"/>''')

# Herzbrille (0.5, 0.5)
heart = 'M0 -40 C-20 -80 -95 -70 -95 -15 C-95 30 -30 60 0 90 C30 60 95 30 95 -15 C95 -70 20 -80 0 -40Z'
svg('heartglasses', 512, 220, G + f'''
<path d="M10 70 Q256 50 502 70" stroke="#c4122e" stroke-width="12" fill="none"/>
<g transform="translate(132 96)"><path d="{heart}" fill="url(#red)" stroke="#7a0616" stroke-width="10"/><path d="M-70 -30 C-66 -56 -40 -60 -28 -44 L-56 6Z" {HL}/></g>
<g transform="translate(380 96)"><path d="{heart}" fill="url(#red)" stroke="#7a0616" stroke-width="10"/><path d="M-70 -30 C-66 -56 -40 -60 -28 -44 L-56 6Z" {HL}/></g>
<path d="M222 70 Q256 54 290 70" stroke="#7a0616" stroke-width="12" fill="none"/>''')

# Augenklappe (Pirat) – Drehpunkt Mitte zwischen den Augen (0.5, 0.5)
svg('eyepatch', 512, 220, G + '''
<path d="M0 30 L512 150" stroke="#111" stroke-width="12"/>
<path d="M0 178 L250 96" stroke="#111" stroke-width="10"/>
<path d="M300 72 Q376 52 446 78 Q470 118 440 160 Q380 196 318 164 Q290 124 300 72Z" fill="url(#blk)" stroke="#000" stroke-width="6"/>
<path d="M322 86 Q360 74 396 80 L340 150 Q316 130 322 86Z" fill="#fff" fill-opacity=".12"/>''')

# Basecap von vorn – Unterkante des Bandes (0.5, 0.70)
svg('basecap', 512, 400, G + '''
<path d="M64 280 Q60 70 256 52 Q452 70 448 280Z" fill="url(#cap)"/>
<path d="M256 52 V280 M150 72 Q130 170 140 280 M362 72 Q382 170 372 280" stroke="#123a7a" stroke-width="5" fill="none" opacity=".6"/>
<circle cx="256" cy="56" r="14" fill="#163f85"/>
<rect x="196" y="150" width="120" height="70" rx="12" fill="#fff" fill-opacity=".9"/>
<text x="256" y="198" font-family="sans-serif" font-weight="900" font-size="38" text-anchor="middle" fill="#1c4a96">Mo</text>
<path d="M56 276 Q256 250 456 276 L452 288 Q256 266 60 288Z" fill="#123a7a"/>
<path d="M40 290 Q256 252 472 290 Q500 330 456 366 Q256 336 56 366 Q12 330 40 290Z" fill="url(#cap)" stroke="#123a7a" stroke-width="6"/>
<path d="M110 80 Q150 64 190 62 Q120 120 110 200Z" fill="#fff" fill-opacity=".18"/>''')

# Hut (Fedora) – Krempe (0.5, 0.82)
svg('fedora', 640, 360, G + '''
<path d="M150 260 Q140 120 190 70 Q250 40 320 70 Q390 40 450 70 Q500 120 490 260Z" fill="url(#felt)"/>
<path d="M240 72 Q320 110 400 72" stroke="#3a2a1c" stroke-width="8" fill="none" opacity=".5"/>
<path d="M148 220 Q320 200 492 220 L492 262 Q320 244 148 262Z" fill="#20160f"/>
<path d="M20 290 Q320 210 620 290 Q630 320 590 330 Q320 280 50 330 Q10 320 20 290Z" fill="url(#felt)" stroke="#3a2a1c" stroke-width="5"/>
<path d="M180 90 Q210 70 240 72 Q190 150 190 220 L170 220Z" fill="#fff" fill-opacity=".14"/>''')

# Zylinder – Unterkante (0.5, 0.88)
svg('tophat', 512, 520, G + '''
<path d="M120 60 Q256 30 392 60 L372 420 Q256 440 140 420Z" fill="url(#blk)"/>
<ellipse cx="256" cy="60" rx="136" ry="26" fill="#2a2a2e"/>
<path d="M138 330 Q256 350 374 330 L370 400 Q256 420 142 400Z" fill="#b3112a"/>
<path d="M20 440 Q256 380 492 440 Q500 470 470 480 Q256 440 42 480 Q12 470 20 440Z" fill="url(#blk)"/>
<path d="M150 80 Q170 70 190 68 L180 320 L160 320Z" fill="#fff" fill-opacity=".14"/>''')

# Krone – Unterkante (0.5, 0.95)
svg('crown', 512, 340, G + '''
<path d="M40 300 L20 70 L140 170 L256 30 L372 170 L492 70 L472 300Z" fill="url(#gold)" stroke="#a0661a" stroke-width="8" stroke-linejoin="round"/>
<rect x="36" y="250" width="440" height="66" rx="12" fill="url(#gold)" stroke="#a0661a" stroke-width="8"/>
<circle cx="20" cy="66" r="18" fill="#fff3c4"/><circle cx="256" cy="26" r="20" fill="#fff3c4"/><circle cx="492" cy="66" r="18" fill="#fff3c4"/>
<ellipse cx="256" cy="283" rx="30" ry="20" fill="#d81b60"/><ellipse cx="140" cy="283" rx="22" ry="16" fill="#1e88e5"/><ellipse cx="372" cy="283" rx="22" ry="16" fill="#43a047"/>
<path d="M60 90 L120 160 L100 250 L70 250Z" fill="#fff" fill-opacity=".25"/>''')

# Bauhelm – Unterkante (0.5, 0.86)
svg('hardhat', 560, 400, G + '''
<path d="M90 300 Q80 70 280 50 Q480 70 470 300Z" fill="url(#yel)"/>
<path d="M240 52 Q230 170 236 300 H324 Q330 170 320 52Z" fill="#f5c400"/>
<path d="M20 300 Q280 270 540 300 L536 340 Q280 312 24 340Z" fill="url(#yel)" stroke="#b98200" stroke-width="6"/>
<path d="M130 100 Q170 70 210 64 Q150 160 150 280 L130 280Z" fill="#fff" fill-opacity=".3"/>''')

# Schnurrbart (Zwirbel) – Mitte (0.5, 0.35)
svg('mustache', 512, 170, G + '''
<path d="M256 50 Q300 24 360 40 Q420 58 450 100 Q480 120 500 92 Q510 70 488 60 Q500 96 470 98 Q430 120 360 116 Q300 110 256 84 Q212 110 152 116 Q82 120 42 98 Q12 96 24 60 Q2 70 12 92 Q32 120 62 100 Q92 58 152 40 Q212 24 256 50Z" fill="url(#hair)" stroke="#2a180c" stroke-width="5"/>''')

# Vollbart – Mund-Loch bei (0.5, 0.30)
svg('beard', 512, 480, G + '''
<path fill-rule="evenodd" d="M20 20 Q30 260 120 380 Q190 470 256 476 Q322 470 392 380 Q482 260 492 20 Q470 120 420 150 Q380 110 330 100 Q256 80 182 100 Q132 110 92 150 Q42 120 20 20Z M196 150 Q256 128 316 150 Q322 190 256 208 Q190 190 196 150Z" fill="url(#hair)" stroke="#2a180c" stroke-width="5"/>
<path d="M150 120 Q256 70 362 120 Q330 136 256 118 Q182 136 150 120Z" fill="#4a2e18"/>''')

# Clownsnase – Mitte
svg('clownnose', 256, 256, G + '<circle cx="128" cy="128" r="112" fill="url(#nose)"/><ellipse cx="92" cy="84" rx="30" ry="20" fill="#fff" fill-opacity=".6"/>')

# Noto-Emojis (3D), verkleinert auf 256 px
noto = sys.argv[1] if len(sys.argv) > 1 else '/tmp/noto'
EM = "1f576 1f453 1f97d 1f3a9 1f9e2 1f452 1f451 1f393 26d1 1fa96 1f380 1f338 1f43d 1f48b 1f496 1f525 1f4a1 2b50 1f3a7 1f9e3".split()
for c in EM:
    im = Image.open(f'{noto}/3D/png/512/emoji_u{c}.png').convert('RGBA').resize((256, 256), Image.LANCZOS)
    im.save(os.path.join(EMOJI, f'{c}.png'), optimize=True)
shutil.copy(f'{noto}/LICENSE', os.path.join(EMOJI, 'LICENSE-noto-emoji.txt'))
open(os.path.join(EMOJI, 'NOTICE.txt'), 'w').write(
    'Emoji-Grafiken: Noto Emoji (3D) von Google, https://github.com/googlefonts/noto-emoji\n'
    'Bilder unter Apache License 2.0 / Schriften unter SIL OFL 1.1 – siehe LICENSE-noto-emoji.txt\n')
print('ok')

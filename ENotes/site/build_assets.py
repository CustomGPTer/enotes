# SPDX-License-Identifier: GPL-3.0-only
# ENotes – Copyright (C) 2026 Jonathan Jackson – torusapps.com
# Forks must keep the torusapps.com credit. See NOTICE.
"""Makes the website's screens, icon, favicon and share picture from the app's test renders.
Run  ./gradlew :app:testDebugUnitTest  first (it writes app/build/shots)."""
import os, subprocess
from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
SHOTS = os.path.join(HERE, '..', 'app', 'build', 'shots')
OUT = os.path.join(HERE, 'template', 'assets')

FG = ('<path fill="#fff" d="M39 30h28a6 6 0 0 1 6 6v36a6 6 0 0 1-6 6H39a6 6 0 0 1-6-6V36a6 6 0 0 1 6-6z"/>'
      '<path fill="#3d6bff" d="M40 39h26a2 2 0 0 1 0 4H40a2 2 0 0 1 0-4z"/>'
      '<path fill="#b4c6ff" d="M40 47h26a2 2 0 0 1 0 4H40a2 2 0 0 1 0-4zM40 55h14a2 2 0 0 1 0 4H40a2 2 0 0 1 0-4z"/>'
      '<circle cx="72" cy="72" r="14" fill="#fff"/><circle cx="72" cy="72" r="11" fill="#2a4fd6"/>'
      '<path fill="#fff" d="M68 71h8a1.5 1.5 0 0 1 1.5 1.5v5A1.5 1.5 0 0 1 76 79h-8a1.5 1.5 0 0 1-1.5-1.5v-5A1.5 1.5 0 0 1 68 71z"/>'
      '<path d="M68.8 71v-2.2a3.2 3.2 0 0 1 6.4 0V71" fill="none" stroke="#fff" stroke-width="2"/>')
GROUP = '<g transform="translate(54 54) scale(1.3) translate(-59.5 -58)">' + FG + '</g>'
# White-only glyph for the More apps card cover.
COVER = ('<g transform="translate(54 54) scale(1.3) translate(-59.5 -58)">'
         '<path fill="#fff" d="M39 30h28a6 6 0 0 1 6 6v36a6 6 0 0 1-6 6H39a6 6 0 0 1-6-6V36a6 6 0 0 1 6-6z"/>'
         '<path fill="#2a4fd6" d="M40 39h26a2 2 0 0 1 0 4H40a2 2 0 0 1 0-4zM40 47h26a2 2 0 0 1 0 4H40a2 2 0 0 1 0-4zM40 55h14a2 2 0 0 1 0 4H40a2 2 0 0 1 0-4z"/>'
         '<circle cx="72" cy="72" r="14" fill="#2a4fd6"/><circle cx="72" cy="72" r="11" fill="#fff"/>'
         '<path fill="#2a4fd6" d="M68 71h8a1.5 1.5 0 0 1 1.5 1.5v5A1.5 1.5 0 0 1 76 79h-8a1.5 1.5 0 0 1-1.5-1.5v-5A1.5 1.5 0 0 1 68 71z"/>'
         '<path d="M68.8 71v-2.2a3.2 3.2 0 0 1 6.4 0V71" fill="none" stroke="#2a4fd6" stroke-width="2"/></g>')


def icon(gid):
    return (f'<svg viewBox="0 0 108 108" aria-hidden="true"><defs><linearGradient id="{gid}" x1="0" y1="0" x2="1" y2="1">'
            f'<stop offset="0" stop-color="#5a86ff"/><stop offset="1" stop-color="#1e3fb8"/></linearGradient></defs>'
            f'<rect width="108" height="108" rx="24" fill="url(#{gid})"/>{GROUP}</svg>')


def main():
    os.makedirs(os.path.join(OUT, 'screens'), exist_ok=True)
    fav = icon('en-icon').replace('<svg ', '<svg xmlns="http://www.w3.org/2000/svg" ').replace(' aria-hidden="true"', '')
    open(os.path.join(OUT, 'favicon.svg'), 'w').write(fav)
    subprocess.run(['rsvg-convert', '-w', '180', '-h', '180', '-o', os.path.join(OUT, 'apple-touch-icon.png'), os.path.join(OUT, 'favicon.svg')], check=True)
    subprocess.run(['rsvg-convert', '-w', '240', '-h', '240', '-o', '/tmp/en-icon240.png', os.path.join(OUT, 'favicon.svg')], check=True)
    from screens import SCREENS
    for name, src, _ in SCREENS:
        im = Image.open(os.path.join(SHOTS, src + '.png')).convert('RGB').resize((786, 1704), Image.LANCZOS)
        im.save(os.path.join(OUT, 'screens', name + '.png'), optimize=True)
    # Share picture, 1200 x 630.
    W, H = 1200, 630
    og = Image.new('RGB', (W, H))
    px = og.load()
    a = (42, 92, 230); b = (9, 12, 20)
    for y in range(H):
        for x in range(W):
            t = min(1.0, max(0.0, (x * 0.8 + y * 0.6) / 1100)) ** 0.7
            px[x, y] = tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))
    ic = Image.open('/tmp/en-icon240.png').convert('RGBA').resize((120, 120), Image.LANCZOS)
    og.paste(ic, (80, 120), ic)
    bold = ImageFont.truetype('/usr/share/fonts/opentype/inter/InterDisplay-ExtraBold.otf', 104)
    reg = ImageFont.truetype('/usr/share/fonts/opentype/inter/Inter-Regular.otf', 34)
    d = ImageDraw.Draw(og)
    d.text((74, 272), 'ENotes', font=bold, fill=(234, 239, 248))
    d.text((80, 410), 'Encrypted notes, drawings and scans.', font=reg, fill=(170, 186, 212))
    d.text((80, 454), 'Free, no adverts, no internet.', font=reg, fill=(170, 186, 212))
    ph = Image.open(os.path.join(SHOTS, '05_home_grid_dark.png')).convert('RGB').resize((290, 628), Image.LANCZOS)
    frame = Image.new('RGBA', (310, 720), (0, 0, 0, 0))
    ImageDraw.Draw(frame).rounded_rectangle((0, 0, 309, 800), 46, fill=(11, 13, 18, 255))
    mask = Image.new('L', ph.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, ph.size[0] - 1, ph.size[1] + 80), 38, fill=255)
    frame.paste(ph, (10, 10), mask)
    og.paste(frame, (770, 60), frame)
    og.save(os.path.join(OUT, 'og.png'), optimize=True)
    print('assets done')


if __name__ == '__main__':
    main()

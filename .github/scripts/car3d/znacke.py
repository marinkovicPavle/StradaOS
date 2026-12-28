"""Crta dve okrugle teksture: plava znacka za haubu i crni poklopac felne -> kadrovi/znacka.png, kadrovi/poklopac.png"""
import math, os
from PIL import Image, ImageDraw
K = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'kadrovi'); S = 1024; C = S / 2
def make(name, ring, field, silver=(214, 218, 224)):
    im = Image.new('RGB', (S, S), silver); d = ImageDraw.Draw(im)
    def disc(r, c): d.ellipse((C - r * C, C - r * C, C + r * C, C + r * C), fill=c)
    disc(.94, ring); disc(.66, silver); disc(.61, field)
    for s in (1, -1):                                   # lovorov venac
        for k in range(15):
            a = math.radians(28 + k * 8.9)
            for rr, tilt in ((.74, .35), (.86, -.35)):
                x, y = C + s * rr * C * math.sin(a), C - rr * C * math.cos(a); b = a * s + s * (math.pi / 2 + tilt); w = .05 * C
                p = [(x + w * math.sin(b), y - w * math.cos(b)), (x + w * .4 * math.cos(b), y + w * .4 * math.sin(b)), (x - w * math.sin(b), y + w * math.cos(b)), (x - w * .4 * math.cos(b), y - w * .4 * math.sin(b))]
                d.polygon(p, fill=silver)
    for k in range(3):                                  # zvezda sa svetlom i tamnom stranom kraka
        a = math.radians(120 * k); tip = (C + .6 * C * math.sin(a), C - .6 * C * math.cos(a))
        for s, c in ((1, (240, 243, 247)), (-1, (150, 156, 166))):
            b = a + s * math.pi / 3; d.polygon([tip, (C, C), (C + .13 * C * math.sin(b), C - .13 * C * math.cos(b))], fill=c)
    im.save(f'{K}/{name}.png')
make('znacka', (8, 40, 135), (12, 52, 150)); make('poklopac', (12, 12, 14), (10, 10, 12))

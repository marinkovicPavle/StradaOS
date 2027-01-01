"""vrata.py IZLAZ - iseca kadrove iz vrata.sh na isti okvir i cuva ih za Doors.java; ispisuje polja (Card.CUT) i proverava ih.

Polja su u pikselima kadra 900x810. Nijedan otvoren deo ne prelazi iz jednog u drugo, pa se svako stanje sastavlja od tri slike.
Kad se menja kadar ili ugao otvaranja, treba ih ponovo izmeriti (razlika otvorenog i zatvorenog kadra)."""
import os, sys
from PIL import Image
K = os.environ.get('KADROVI', os.path.join(os.path.dirname(os.path.abspath(__file__)), 'kadrovi')); W, BOX = 236, (121, 17, 779, 760)
LEVO = [(0, 0, 300, 810), (300, 248, 345, 546), (300, 546, 316, 810)]
POLJA = [LEVO, [(900 - c, b, 900 - a, d) for a, b, c, d in LEVO], [(300, 0, 600, 248), (345, 248, 555, 310)], [(316, 546, 584, 810)]]
k = W / (BOX[2] - BOX[0]); H = round((BOX[3] - BOX[1]) * k)
def mali(ime):   # premnozena providnost pri smanjivanju, inace ivice potamne
    return Image.open(f'{K}/{ime}_180.png').convert('RGBA').crop(BOX).convert('RGBa').resize((W, H), Image.LANCZOS).convert('RGBA')
def polje(r): return tuple(max(0, min(m, round((v - o) * k))) for v, o, m in zip(r, (BOX[0], BOX[1]) * 2, (W, H) * 2))
if __name__ == '__main__':
    out = sys.argv[1]; os.makedirs(out, exist_ok=True); tot = 0
    for ime, n in [('vz', 'closed')] + [(f'v{b}{i}', f'{b}{i}') for b in 'ar' for i in (1, 2, 3)]:
        f = f'{out}/{n}.webp'; mali(ime).save(f, 'WEBP', quality=88, alpha_quality=95, method=6); tot += os.path.getsize(f)
    print((W, H), round(tot / 1024), 'KB'); print('{' + ', '.join('{' + ', '.join('{%d, %d, %d, %d}' % polje(r) for r in p) + '}' for p in POLJA) + '}')

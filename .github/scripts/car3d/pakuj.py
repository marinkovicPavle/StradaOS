"""pakuj.py IZLAZ_DAN IZLAZ_NOC [sirina] - sastavlja svih 48 dnevnih i nocnih kadrova, sece ih na isti okvir i cuva kao WebP."""
import os, sys
from concurrent.futures import ThreadPoolExecutor
from PIL import Image
import numpy as np
import sastavi
DAN, NOC = os.environ.get('DAN', 'dan'), os.environ.get('NOC', 'noc')   # imena kadrova iz render.py
K = sastavi.K; N = 48; ANG = ['%g' % (k * 360 / N) for k in range(N)]
def main(day, night, w=500, q=80):
    with ThreadPoolExecutor(4) as ex: list(ex.map(lambda t: sastavi.comp(*t), [(s, a) for s in (DAN, NOC) for a in ANG]))
    im = {(s, a): Image.open(f'{K}/{s}_f{a}.png') for s in (DAN, NOC) for a in ANG}
    # okvir je zajednicki za oba skupa, da se auto ne pomeri kad se svetla upale; sece se po samom autu, a odraz ide do ivice
    b = None
    for a in ANG:
        q0 = Image.open(f'{K}/{DAN}_{a}.png').getchannel('A').point(lambda v: 255 if v > 8 else 0).getbbox()
        b = q0 if b is None else (min(b[0], q0[0]), min(b[1], q0[1]), max(b[2], q0[2]), max(b[3], q0[3]))
    W, H = im[DAN, '0'].size; m = 14; cx = W / 2; half = max(cx - b[0], b[2] - cx) + m
    box = (round(cx - half), b[1] - m, round(cx + half), min(H, b[3] + round((b[3] - b[1]) * .2))); h = round((box[3] - box[1]) * w / (box[2] - box[0])); tot = {}
    # meka ivica na sve cetiri strane: odraz i sjaj nestaju pre kraja slike
    fy = np.clip((h - 1 - np.arange(h)) / (h * .13), 0, 1) ** 1.2; fx = np.clip(np.minimum(np.arange(w), w - 1 - np.arange(w)) / 7, 0, 1)
    fade = (fy[:, None] * fx[None]).astype(np.float32)
    for (s, a), i in im.items():
        d = day if s == DAN else night; os.makedirs(d, exist_ok=True); z = i.crop(box)
        p = np.asarray(z).astype(np.float32) / 255; p = np.concatenate([p[..., :3] * p[..., 3:], p[..., 3:]], -1)      # smanjivanje sa pomnozenom alfom, bez tamnih ivica
        r = np.stack([np.asarray(Image.fromarray(p[..., k]).resize((w, h), Image.LANCZOS)) for k in range(4)], -1).clip(0, 1)
        al = r[..., 3:]; r = np.concatenate([(r[..., :3] / np.maximum(al, 1e-4)).clip(0, 1), al * fade[..., None]], -1)
        f = f'{d}/{ANG.index(a):02d}.webp'; Image.fromarray((r * 255 + .5).astype(np.uint8), 'RGBA').save(f, 'WEBP', quality=q, alpha_quality=90, method=6); tot[s] = tot.get(s, 0) + os.path.getsize(f)
    print('okvir', box, 'kadar', (w, h), {k: round(v / 1024) for k, v in tot.items()}, 'KB')
if __name__ == '__main__': main(sys.argv[1], sys.argv[2], int(sys.argv[3]) if len(sys.argv) > 3 else 500)

"""sastavi.py IME UGAO[,UGAO..] - auto + odraz + svetlosna mrlja + sjaj farova -> kadrovi/IME_fUGAO.png (providno)"""
import sys, os, numpy as np
from PIL import Image, ImageFilter
K = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'kadrovi')
def load(f):
    a = np.asarray(Image.open(f).convert('RGBA')).astype(np.float32) / 255; return a[..., :3], a[..., 3:]
def over(cf, af, cb, ab):
    a = af + ab * (1 - af); return (cf * af + cb * ab * (1 - af)) / np.maximum(a, 1e-6), a
def comp(ime, ang, k=.24):
    p = f'{K}/{ime}_{ang}'
    c, a = load(p + '.png'); r, ra = load(p + '_m.png'); z = load(p + '_z.png')[0][..., :1]
    ra = ra * np.clip(z, 0, 1) ** 1.6 * k
    H, W = a.shape[:2]; yy, xx = np.mgrid[0:H, 0:W]; ys, xs = np.where(a[..., 0] > .5)
    by, ty, x0, x1 = ys.max(), ys.min(), xs.min(), xs.max(); cy = by - (by - ty) * .1
    A = (np.exp(-(((xx - (x0 + x1) / 2) / ((x1 - x0) * .31)) ** 2 + ((yy - cy) / ((by - ty) * .17)) ** 2)) * .2)[..., None].astype(np.float32)
    C = np.ones_like(c) * np.array([.62, .72, .86], np.float32)
    C, A = over(r, ra, C, A); C, A = over(c, a, C, A)
    if os.path.exists(p + '_o.png'):
        o = load(p + '_o.png')[0]; mx = c.max(-1, keepdims=True)
        d = c * a * np.clip((np.clip(c - o, 0, 1).max(-1, keepdims=True) - .08) / .25, 0, 1) * (mx > .35); g = 0
        for rad, w in ((W * .006, .9), (W * .02, .8), (W * .05, .6)):
            g = g + w * np.stack([np.asarray(Image.fromarray((d[..., i] * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(rad))) for i in range(3)], -1) / 255.
        g = np.clip(g, 0, 1); ga = g.max(-1, keepdims=True); P = C * A * (1 - ga) + g; A = ga + A * (1 - ga); C = P / np.maximum(A, 1e-6)
    Image.fromarray((np.clip(np.concatenate([C, A], -1), 0, 1) * 255 + .5).astype(np.uint8), 'RGBA').save(f'{K}/{ime}_f{ang}.png')
if __name__ == '__main__':
    for t in sys.argv[2].split(','): comp(sys.argv[1], t)

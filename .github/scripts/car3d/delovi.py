"""Delovi kojih nema u modelu: felna sa pet duplih krakova (mere uzete sa Pavlove fotografije) i ravna plava znacka na haubi."""
import bpy, bmesh, math, os
from mathutils import Vector
from mathutils.bvhtree import BVHTree
K = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'kadrovi')
def lin(tab, x):
    if x <= tab[0][0]: return tab[0][1]
    for (a, p), (b, q) in zip(tab, tab[1:]):
        if x <= b: return p + (q - p) * (x - a) / (b - a)
    return tab[-1][1]
def smooth(tab, x, h=.012): return sum(lin(tab, x + k * h) for k in (-1, -.5, 0, .5, 1)) / 5
# udeo poluprecnika -> ugao u stepenima, 0 = sredina velikog otvora, 36 = sredina malog
FB = [(.2, 0), (.23, 4.5), (.25, 6.8), (.3, 10.5), (.35, 13), (.4, 15), (.5, 18.4), (.6, 20.3), (.7, 20.6), (.8, 18.6), (.9, 14.8), (.94, 12.8), (.955, 11.5)]
FS = [(.285, 21), (.35, 22.6), (.4, 24), (.5, 26.2), (.6, 27.4), (.7, 27.2), (.8, 25.8), (.9, 23), (.95, 21.7), (.97, 21.2)]
HB = [(.365, .02), (.38, 3.2), (.4, 5.6), (.5, 11.7), (.6, 14.4), (.7, 15), (.78, 13.6), (.81, 11.6), (.95, 10.6)]
HS = [(.385, 35.98), (.395, 33), (.42, 31.3), (.5, 30.7), (.6, 30.3), (.7, 29.8), (.76, 29.1), (.81, 28.3), (.965, 23.2)]
DB = [(.2, 0), (.24, .2), (.3, .7), (.365, 1), (.81, 1), (.94, .16), (.955, 0)]
DS = [(.285, 0), (.31, .22), (.35, .6), (.385, 1), (.81, 1), (.962, .16), (.975, 0)]
def wheel(X, R, depth=.046):
    rs = sorted({round(.14 + .86 * i / 110, 4) for i in range(111)} | {.365, .385, .81, .955, .975})
    seg = (6, 10, 8, 10, 6)
    def half(r):
        hb, fb, fs, hs = lin(HB, r), smooth(FB, r), smooth(FS, r), lin(HS, r); fb = max(fb, .04); hb = min(hb, fb * .97); hs = max(hs, fs + .02)
        x0 = X - .003 - .02 * (1 - r) ** 1.6 - (.004 * ((r - .985) / .015) ** 2 if r > .985 else 0)
        f = lambda t: (math.sqrt(t * t + .03) - .1732) / (math.sqrt(1.03) - .1732)
        db, ds, out = lin(DB, r) * depth, lin(DS, r) * depth, []
        for s, (a, b) in enumerate(((0, hb), (hb, fb), (fb, fs), (fs, hs), (hs, 36))):
            for k in range(seg[s] + (s == 4)):
                t = k / seg[s]; x = x0 - (db if s == 0 else db * f(1 - t) if s == 1 else 0 if s == 2 else ds * f(t) if s == 3 else ds); out.append((a + (b - a) * t, x))
        return out
    V, F, n = [], [], sum(seg)
    for r in rs:
        h = half(r); row = h + [(72 - a, x) for a, x in h[-2:0:-1]]
        for q in range(5):
            for a, x in row: t = math.radians(a + 72 * q); V.append((x, r * R * math.sin(t), r * R * math.cos(t)))
    M = 10 * n; bh, sh = seg[0], n - seg[4]
    for i in range(len(rs) - 1):
        mid = (rs[i] + rs[i + 1]) / 2
        for j in range(M):
            c = j % (2 * n); c = c if c < n else 2 * n - 1 - c
            if (c < bh and .365 < mid < .81) or (c >= sh and .385 < mid < .81): continue
            F.append((i * M + j, i * M + (j + 1) % M, (i + 1) * M + (j + 1) % M, (i + 1) * M + j))
    me = bpy.data.meshes.new('felna'); me.from_pydata(V, [], F)
    b = bmesh.new(); b.from_mesh(me); bmesh.ops.remove_doubles(b, verts=b.verts, dist=2e-5); bmesh.ops.recalc_face_normals(b, faces=b.faces); b.to_mesh(me); b.free()
    for f in me.polygons: f.use_smooth = True
    return me
def disc(name, r, dome, seg=48, rings=8):
    """Ispupcen krug u ravni YZ, okrenut ka +X, sa UV slikom preko cele povrsine."""
    V, F, U = [(dome, 0, 0)], [], [(.5, .5)]
    for i in range(1, rings + 1):
        q = i / rings
        for k in range(seg): t = 2 * math.pi * k / seg; V.append((dome * (1 - q ** 4), q * r * math.sin(t), q * r * math.cos(t))); U.append((.5 + .5 * q * math.sin(t), .5 + .5 * q * math.cos(t)))
    for k in range(seg): F.append((0, 1 + (k + 1) % seg, 1 + k))
    for i in range(rings - 1):
        for k in range(seg): a, b = 1 + i * seg + k, 1 + i * seg + (k + 1) % seg; F.append((a, b, b + seg, a + seg))
    me = bpy.data.meshes.new(name); me.from_pydata(V, [], F); uv = me.uv_layers.new(name='uv')
    for l in me.loops: uv.data[l.index].uv = U[l.vertex_index]
    for f in me.polygons: f.use_smooth = True
    return me
def picture(name, metal=0, rough=.45, coat=0):
    m = bpy.data.materials.new(name); m.use_nodes = True; nt = m.node_tree; b = nt.nodes['Principled BSDF']; t = nt.nodes.new('ShaderNodeTexImage')
    t.image = bpy.data.images.load(f'{K}/{name}.png'); nt.links.new(t.outputs[0], b.inputs['Base Color'])
    b.inputs['Metallic'].default_value, b.inputs['Roughness'].default_value, b.inputs['Coat Weight'].default_value = metal, rough, coat; b.inputs['Specular IOR Level'].default_value = .25
    return m
def on_hood(hood, y, me):
    """Polozi znacku na haubu: zrak odozgo nadje mesto i nagib lima."""
    dg = bpy.context.evaluated_depsgraph_get(); inv = hood.matrix_world.inverted(); xs = [(hood.matrix_world @ v.co).x for v in hood.data.vertices]; cx = (min(xs) + max(xs)) / 2
    t = BVHTree.FromObject(hood, dg); p, n, *_ = t.ray_cast(inv @ Vector((cx, y, 2)), inv.to_3x3() @ Vector((0, 0, -1)))
    p, n = hood.matrix_world @ p, (hood.matrix_world.to_3x3() @ n).normalized(); n = n if n.z > 0 else -n
    o = bpy.data.objects.new('znacka', me); bpy.context.scene.collection.objects.link(o)
    up = (Vector((0, 1, 0)) - n * n.y).normalized(); side = up.cross(n)      # vrh zvezde ka vetrobranu
    from mathutils import Matrix
    o.matrix_world = Matrix.Translation(p + n * .0015) @ Matrix((n, side, up)).transposed().to_4x4(); print('ZNACKA', [round(q, 3) for q in p], [round(q, 2) for q in n]); return o

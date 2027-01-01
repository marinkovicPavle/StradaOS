"""Kadrovi W204: auto, odraz u podu i (za noc) prolaz bez svetala. SAMO PROCESOR, v. cpu.sh.
./cpu.sh kadrovi/w204.blend --python render.py -- ime=a config=avant|amg look=studio|night lights=0|1 wheel= ang=45,225 w=1000 samples=24"""
import bpy, bmesh, sys, math, os, time
from mathutils import Matrix, Vector
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__))); import delovi
A = dict(ime='x', config='avant', look='studio', wheel='', paint='775', ang='45', w='1000', samples='24', elev='11', lights='0', lak='svila', lens='85', odraz='1', hw='.56', vrata='', boja='a')
A.update(a.split('=', 1) for a in sys.argv[sys.argv.index('--') + 1:])
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'kadrovi', A['ime'] + '_')
sc = bpy.context.scene
V = {'avant': {'bumper_F_a', 'bumper_R_a', 'avant'},
     'amg': {'bumper_F_amg', 'bumper_RAMG', 'AMG', 'etk800_exhausttip_L_oval', 'etk800_exhausttip_R_oval', 'sedan_spoiler_lip_cf'}}
WH = {'06a': 'wheel_06a_19x9', '06b': 'wheel_06b_19x9', 'adg': 'wheel_adg', 'basic': 'wheel_basic', 'sport': 'wheel_sport'}
custom = A['wheel'] == 'pavle'
wheel = None if custom else WH[A['wheel'] or {'avant': '06a', 'amg': 'sport'}[A['config']]]
other = V['amg' if A['config'] == 'avant' else 'avant']
lit, glows = A['lights'] == '1', []

# zavrsnica laka: metalnost, hrapavost, zavrsni sloj i njegova hrapavost; pa hrapavost hroma i stakla, jacina svetla, kontrast slike
LAK = {'sjaj': (.9, .27, 1, .02, .09, .28, 1, 'AgX - Medium High Contrast'),
       'svila': (.85, .4, .3, .3, .22, .4, .72, 'AgX - Medium High Contrast'),
       'mat': (.5, .55, 0, .5, .32, .5, .72, 'AgX - Medium High Contrast')}[A['lak']]
CR, soft = LAK[3], A['lak'] != 'sjaj'

def mat(m, color, metal=0, rough=.4, coat=0, off=0, on=None, gcol=None):
    m.use_nodes = True; nt = m.node_tree; nt.nodes.clear()
    b, o = nt.nodes.new('ShaderNodeBsdfPrincipled'), nt.nodes.new('ShaderNodeOutputMaterial'); nt.links.new(b.outputs[0], o.inputs[0])
    on = off if on is None else on
    for k, v in (('Base Color', (*color, 1)), ('Metallic', metal), ('Roughness', rough), ('Coat Weight', coat), ('Coat Roughness', CR),
                 ('Emission Color', (*(gcol or color), 1)), ('Emission Strength', on if lit else off)): b.inputs[k].default_value = v
    if on != off: glows.append((b.inputs['Emission Strength'], off))
    return m

def glass(m, tint, ior):
    m.use_nodes = True; nt = m.node_tree; nt.nodes.clear(); N = nt.nodes.new
    o, mx, f, t, g = N('ShaderNodeOutputMaterial'), N('ShaderNodeMixShader'), N('ShaderNodeFresnel'), N('ShaderNodeBsdfTransparent'), N('ShaderNodeBsdfGlossy')
    f.inputs['IOR'].default_value = ior; t.inputs[0].default_value = (*tint, 1); g.inputs['Roughness'].default_value = .01 if ior < 1.4 else LAK[5]
    for a, b in ((f.outputs[0], mx.inputs[0]), (t.outputs[0], mx.inputs[1]), (g.outputs[0], mx.inputs[2]), (mx.outputs[0], o.inputs[0])): nt.links.new(a, b)

SIVA = {'sjaj': (.40, .415, .43), 'svila': (.29, .302, .318), 'mat': (.2, .209, .222)}[A['lak']]
PAINT = {'775': (SIVA, LAK[0], LAK[1])}[A['paint']]   # Iridium Silver
for m in bpy.data.materials:
    n = m.name
    if n.startswith('w204_paint'): mat(m, *PAINT, LAK[2])
    elif n == 'LENS': glass(m, (.96, .97, 1), 1.35)
    elif n == 'GRILLE': mat(m, (.012, .012, .013), 0, .35)
    elif 'glass' in n and 'w2042' not in n: glass(m, (.3, .32, .34), 1.42)
    elif n.startswith(('w204_black', 'BLACK')): mat(m, (.012, .012, .013), 0, .38)
    elif n.startswith(('w204_chrome', 'heab_ccl', 'material_0', 'mb_ccl')): mat(m, (.88, .89, .9), 1, LAK[4])
    elif n.startswith('chassis'): mat(m, (.006, .006, .006), 0, .75)
    elif n.startswith('heb2_ccl'): mat(m, (.8, .82, .85), 1, .12)
    elif n.startswith(('w204_hb', 'w204_headlight2')): mat(m, (.8, .82, .85), 1, .1, on=9, gcol=(.85, .93, 1))
    elif n.startswith('w204_headlight'): mat(m, (.9, .9, .92), 1, .12, on=4, gcol=(.85, .93, 1))
    elif n.startswith(('w204_taillight', 'w204_chmsl', 'brak_ccl')): mat(m, (.35, .004, .006), 0, .15, 1, .2, .75, (1, .006, .004))
    elif n.startswith('w2042_glass'): glass(m, (.75, .03, .03), 1.45)
    elif n.startswith('w204_lightst'): mat(m, (.6, .02, .02), .3, .2, 1, .3, 1.6, (1, .03, .02))
    elif 'signal' in n: mat(m, (.5, .45, .4), .6, .18, 1)
    elif 'mirror' in n: mat(m, (.8, .82, .85), 1, .03)
    elif n.startswith(('etk_wheel', 'wheel.0')): mat(m, (.62, .63, .65), 1, .24, .4)
    elif n.startswith('etk'): mat(m, (.01, .01, .01), 0, .7)
    else: mat(m, (.03, .03, .033), 0, .6)
def own(o, name, *a):   # ista meka srebrna samo na ovom delu, original ostaje hrom
    m = bpy.data.materials.get(name) or mat(bpy.data.materials.new(name), *a)
    for sl in o.material_slots:
        if sl.material.name.startswith(('w204_chrome', 'heab_ccl', 'heb2_ccl', 'material_0')): sl.material = m
for o in bpy.data.objects:
    if o.type != 'MESH': continue
    if o['part'] == 'avant': own(o, 'MASKA', (.72, .735, .75), 1, .27, .5)
    if o['part'].startswith('headlight_'): own(o, 'FAR', (.86, .88, .9), 1, .3)
    if o['part'] == 'bumper_F_a' and o.material_slots[0].material.name.startswith('w204_paint'):   # sav po sredini branika
        bm = bmesh.new(); bm.from_mesh(o.data); bmesh.ops.remove_doubles(bm, verts=[v for v in bm.verts if abs((o.matrix_world @ v.co).x - .002) < .02], dist=.0015); bm.to_mesh(o.data); bm.free()
        at = o.data.attributes.get('custom_normal')
        if at: o.data.attributes.remove(at)
        o.data.shade_smooth(); o.data.set_sharp_from_angle(angle=math.radians(38))
new = lambda n, *a: mat(bpy.data.materials.new(n), *a)
RUB, DISC, DARK = new('RUB', (.013, .013, .014), 0, .62), new('DISC', (.5, .5, .5), 1, .3), new('DARK', (.008, .008, .008), 0, .8)
wo = []
for o in list(bpy.data.objects):
    if o.type != 'MESH': continue
    p = o['part']
    if p == wheel: wo.append(o)
    if p in other or p.startswith('wheel') or p == 'hoodbadgee': o.hide_render = True   # bez nisana
    if p == 'hood' and o.material_slots[0].material.name.startswith('w204_paint'): hood = o
    if p != 'bumper_F_a':
        for f in o.data.polygons: f.use_smooth = True

def lathe(name, prof, mt, seg=96):
    n = len(prof); c = [2 * math.pi * k / seg for k in range(seg)]
    me = bpy.data.meshes.new(name)
    me.from_pydata([(x, r * math.cos(t), r * math.sin(t)) for t in c for x, r in prof], [],
                   [(k * n + i, k * n + i + 1, (k + 1) % seg * n + i + 1, (k + 1) % seg * n + i) for k in range(seg) for i in range(n - 1)])
    me.materials.append(mt)
    for f in me.polygons: f.use_smooth = True
    return me
# model nema gume: guma, bubanj i disk se prave oko izabrane felne
if custom: R, X = .232, .1
else:
    pts = [o.matrix_world @ v.co for o in wo for v in o.data.vertices]
    R, X = max(math.hypot(v.y, v.z) for v in pts), max(v.x for v in pts)
RT = .322
parts = [lathe('guma', [(X-.215, R-.012), (X-.222, R+.012), (X-.222, RT-.03), (X-.205, RT-.006), (X-.18, RT), (X-.03, RT), (X-.008, RT-.006), (X+.008, RT-.03), (X+.008, R+.02), (X+.001, R+.002), (X-.006, R-.012)], RUB),
         lathe('bubanj', [(X-.21, R-.004), (X-.16, R-.03), (X-.03, R-.03), (X-.008, R-.006)], DISC),
         lathe('disk', [(X-.115, 0), (X-.115, .165), (X-.135, .165), (X-.135, 0)], DISC), lathe('iza', [(X-.15, 0), (X-.15, R-.03)], DARK)]
if custom:
    fm = delovi.wheel(X, R); fm.materials.append(new('FELNA', (.47, .485, .505), .9, .3, .6)); parts.append(fm)
    cap = delovi.disc('poklopac', R * .155, .004); cap.materials.append(delovi.picture('poklopac')); cap.transform(Matrix.Translation((X - .02, 0, 0))); parts.append(cap)
    for k in range(5):   # rupe za srafove
        t = math.radians(36 + 72 * k); b = delovi.disc('sraf', R * .052, .0004); b.materials.append(DARK); b.transform(Matrix.Translation((X - .0148, .238 * R * math.sin(t), .238 * R * math.cos(t)))); parts.append(b)
badge = delovi.disc('znacka', .031, .003); badge.materials.append(delovi.picture('znacka')); delovi.on_hood(hood, -2.075, badge)
for y in (-1.4315, 1.365):
    for s in (1, -1):
        T = Matrix.Translation((s * (.877 - X), y, .318)) @ (Matrix.Identity(4) if s > 0 else Matrix.Rotation(math.pi, 4, 'Z'))
        for o in wo:
            n = o.copy(); n.hide_render = False; sc.collection.objects.link(n); n.matrix_world = T @ o.matrix_world
        for me in parts:
            n = bpy.data.objects.new(me.name, me); sc.collection.objects.link(n); n.matrix_world = T

# otvoreni delovi za obavestenje o vratima (v. vrata.sh): vrata=0.3.4 redom kao KEYS u Doors.java, boja=a narandzasto ili r crveno
MOVING = [(['door_FL', 'door_FL.001', 'lajsnaFL', 'doorglass_FL', 'mirror_L'], (.86, -.78, 0), 'Z', -58), (['door_FR', 'door_FR.001', 'lajsnaFR', 'doorglass_FR', 'mirror_R'], (-.86, -.78, 0), 'Z', 58),
          (['door_RL_sedan', 'door_RL_sedan.001', 'lajsnaRL', 'doorglass_RL_sedan'], (.87, .37, 0), 'Z', -58), (['door_RR_sedan', 'door_RR_sedan.001', 'lajsnaRR', 'doorglass_RR_sedan'], (-.87, .37, 0), 'Z', 58),
          (['trunk_sedan'], (0, 1.90, 1.08), 'X', 62), (['hood', 'hoodbadgee'], (0, -.84, .98), 'X', -48)]
if A['vrata']:
    B = {'a': (.55, .11, 0), 'r': (.42, .004, .004)}[A['boja']]
    M1, M2, M3 = (mat(bpy.data.materials.new('otvoreno'), tuple(x * k for x in B), me, .32, .8, .95 * e, .95 * e, B) for k, me, e in ((1, .2, 1), (.3, 0, .35), (.55, 0, .5)))   # lim, unutrasnjost, staklo
    for k in map(int, A['vrata'].split('.')):
        names, hin, ax, deg = MOVING[k]; T = Matrix.Translation(Vector(hin)); T = T @ Matrix.Rotation(math.radians(deg), 4, ax) @ T.inverted()
        for o in list(bpy.data.objects):
            if o.type != 'MESH' or o.get('part') not in names: continue
            o.matrix_world = T @ o.matrix_world
            for sl in o.material_slots:
                n = sl.material.name; nm = None if 'chrome' in n or 'mirror' in n else M3 if 'glass' in n else M1 if n.startswith('w204_paint') else M2 if n.startswith(('w204_das', 'w204_black')) else None
                if nm: sl.link = 'OBJECT'; sl.material = nm

# svetla i kamera su na istom obrtnom nosacu: isto kao da se auto okrece u studiju
rig = bpy.data.objects.new('rig', None); sc.collection.objects.link(rig); rig.location = (0, .13, 0)
def area(loc, e, sx, sy, col=(1, 1, 1)):
    l = bpy.data.lights.new('l', 'AREA'); l.shape = 'RECTANGLE'; k = 1.7 if soft else 1; l.size, l.size_y, l.energy, l.color = sx * k, sy * (1.15 if soft else 1), e * LAK[6], col
    o = bpy.data.objects.new('l', l); sc.collection.objects.link(o); o.parent = rig; o.location = loc; o.visible_camera = False
    o.rotation_euler = (Vector((0, 0, .6)) - Vector(loc)).to_track_quat('-Z', 'Y').to_euler()
sc.world = bpy.data.worlds.new('w'); sc.world.use_nodes = True; nt = sc.world.node_tree; bg = nt.nodes['Background']
tc, sp, cr = (nt.nodes.new(k) for k in ('ShaderNodeTexCoord', 'ShaderNodeSeparateXYZ', 'ShaderNodeValToRGB'))
nt.links.new(tc.outputs['Generated'], sp.inputs[0]); nt.links.new(sp.outputs[2], cr.inputs[0]); nt.links.new(cr.outputs[0], bg.inputs[0])
e = cr.color_ramp.elements; e[0].position, e[1].position = 0, .55
if A['look'] == 'studio':
    e[0].color, e[1].color, bg.inputs[1].default_value = (.05, .052, .056, 1), (.42, .44, .48, 1), .5 if soft else .75
    area((0, 1.6, 4.2), 300, 1.7, 5.5); area((-5, -2.5, 2.4), 260, 1.2, 5, (1, .98, .95)); area((5, -1.5, 1.8), 130, 1, 5, (.92, .96, 1))
    area((-3.5, 4.5, 2.2), 240, 4, .7); area((3.5, 4.5, 2.2), 240, 4, .7)
    area((0, -6.5, 2.6), 150, 6, 1.4)
else:
    e[0].color, e[1].color, bg.inputs[1].default_value = (.014, .016, .021, 1), (.075, .09, .125, 1), .8 if soft else 1
    area((0, 1.6, 3.8), 230, 1, 6, (.86, .93, 1)); area((-3.2, -5, 2.6), 90, 3.5, .8, (.9, .95, 1))
    area((-4.8, 1.4, 1.9), 170, .6, 5, (.72, .85, 1)); area((4.8, 1.4, 1.9), 170, .6, 5, (.72, .85, 1))
cam = bpy.data.cameras.new('c'); cam.lens = float(A['lens']); co = bpy.data.objects.new('c', cam); sc.collection.objects.link(co); co.parent = rig; sc.camera = co
d, el, tz = cam.lens / 36 * 5.35, math.radians(float(A['elev'])), .5
co.location = (0, -d * math.cos(el), tz + d * math.sin(el)); co.rotation_euler = (Vector((0, 0, tz)) - co.location).to_track_quat('-Z', 'Y').to_euler()

sc.render.engine = 'CYCLES'; c = sc.cycles
c.device = 'CPU'; c.denoiser = 'OPENIMAGEDENOISE'; c.denoising_use_gpu = False   # nikad GPU na ovom Mac-u
c.max_bounces, c.transparent_max_bounces = 6, 12
sc.render.use_persistent_data = True; sc.render.film_transparent = True
W = int(A['w']); sc.render.resolution_x, sc.render.resolution_y = W, int(W * float(A['hw']))
sc.render.image_settings.file_format = 'PNG'; sc.render.image_settings.color_mode = 'RGBA'
def shoot(suffix, raw=False):
    sc.view_settings.view_transform = 'Raw' if raw else 'AgX'; sc.view_settings.look = 'None' if raw else LAK[7]
    c.samples, c.use_denoising = (4, False) if raw else (int(A['samples']), True)
    for a in A['ang'].split(','):
        t = time.time(); rig.rotation_euler = (0, 0, math.radians(float(a))); sc.render.filepath = OUT + a + suffix + '.png'
        bpy.ops.render.render(write_still=True); print('T', a + suffix, round(time.time() - t, 1), flush=True)
shoot('')
if A['odraz'] == '1':
    for o in bpy.data.objects:   # odraz: ceo auto preslikan ispod poda
        if o.type == 'MESH': o.matrix_world = Matrix.Scale(-1, 4, (0, 0, 1)) @ o.matrix_world
    shoot('_m')
    zm = bpy.data.materials.new('ZM'); zm.use_nodes = True; n = zm.node_tree; n.nodes.clear()   # visina kao siva slika, za bledenje odraza
    g, q, r, em, ou = (n.nodes.new('ShaderNode' + k) for k in ('NewGeometry', 'SeparateXYZ', 'MapRange', 'Emission', 'OutputMaterial'))
    r.inputs['From Min'].default_value, r.inputs['From Max'].default_value = -.75, 0
    for a, b in ((g.outputs['Position'], q.inputs[0]), (q.outputs[2], r.inputs[0]), (r.outputs[0], em.inputs[0]), (em.outputs[0], ou.inputs[0])): n.links.new(a, b)
    vl = bpy.context.view_layer; vl.material_override = zm; shoot('_z', True); vl.material_override = None
    for o in bpy.data.objects:
        if o.type == 'MESH': o.matrix_world = Matrix.Scale(-1, 4, (0, 0, 1)) @ o.matrix_world
if lit and glows and A['odraz'] == '1':
    for s, off in glows: s.default_value = off
    shoot('_o')

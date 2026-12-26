#!/usr/bin/env python3
"""Slike auta odozgo za obaveštenje o vratima (Doors.java) iz .glb modela, Blenderom.

Upotreba (bpy iz pip-a, Python 3.11):
    pip install bpy==4.2.0 pillow
    python doors_render.py model.glb app/src/main/assets/doors

Pravi dve slike istog kadra: closed.webp (sve zatvoreno) i open.webp (sva vrata, gepek i hauba otvoreni i crveni).
Doors.java od njih sastavlja svako stanje: isečak otvorenog dela uzima iz open.webp, ostalo iz closed.webp. Kad se
menja kadar ili ugao otvaranja, treba proveriti i isečke (Card.CUT).

Model: „Mercedes-Benz W204 2007-2014", autor Mercedesiarz_2025 (sketchfab.com/szymonpasterczyk), CC BY 4.0. Gleda ka
-Y, leva strana je +X. Koriste se samo navedeni spoljni delovi osnovne limuzine; boja je Iridium Silver 775.
"""
import math
import os
import sys
import tempfile

W, H, SAMPLES, METERS = 400, 480, 64, 5.0   # METERS: koliko metara staje u visinu slike
BODY = ['body_sedan', 'windshield', 'rearglass_sedan', 'roof_sedan', 'bumper_F_a', 'bumper_R_a', 'fender_L', 'fender_R',
        'headlight_halogen_L', 'headlight_halogen_R', 'headlightglass_halogen_L', 'headlightglass_halogen_R', 'taillight_euro_L',
        'taillight_euro_R', 'seat_FL', 'seat_FR', 'seats_R', 'steer', 'tubs', 'dash', 'hub_F', 'hub_R', 'engbaycrap', 'engine_m271',
        'radsupport', 'radiator']
# pokretni delovi: mreže, tačka šarke, osa i ugao otvaranja u stepenima
MOVING = [
    (['door_FL', 'door_FL.001', 'lajsnaFL', 'doorglass_FL', 'mirror_L'], (.86, -.78, 0), 'Z', -62),
    (['door_FR', 'door_FR.001', 'lajsnaFR', 'doorglass_FR', 'mirror_R'], (-.86, -.78, 0), 'Z', 62),
    (['door_RL_sedan', 'door_RL_sedan.001', 'lajsnaRL', 'doorglass_RL_sedan'], (.87, .37, 0), 'Z', -62),
    (['door_RR_sedan', 'door_RR_sedan.001', 'lajsnaRR', 'doorglass_RR_sedan'], (-.87, .37, 0), 'Z', 62),
    (['trunk_sedan'], (0, 1.90, 1.08), 'X', 62),
    (['hood', 'hoodbadgee'], (0, -.84, .98), 'X', -48),
]


def part(o):
    """Naziv dela: mreže su u modelu nazvane po materijalu, a deo je prvi roditelj sa pravim imenom."""
    while o.parent and ('-material' in o.name or o.name.startswith('Object_')):
        o = o.parent
    return o.name[5:] if o.name.startswith('w204_') else ''


def render(model, tmp):
    import bpy
    from mathutils import Matrix, Vector

    bpy.ops.wm.read_factory_settings(use_empty=True)
    bpy.ops.import_scene.gltf(filepath=model)
    sc = bpy.context.scene
    moving = []
    for o in list(bpy.data.objects):
        if o.type != 'MESH':
            continue
        n = part(o)
        m = [x for x in MOVING if n in x[0]]
        if m:
            moving.append((o, m[0]))
        elif n not in BODY:
            o.hide_render = True

    def mat(m, color, metallic, rough, coat=0.0, glow=0.0):
        m.use_nodes = True
        nt = m.node_tree
        nt.nodes.clear()
        b, out = nt.nodes.new('ShaderNodeBsdfPrincipled'), nt.nodes.new('ShaderNodeOutputMaterial')
        nt.links.new(b.outputs[0], out.inputs[0])
        for k, v in (('Base Color', (*color, 1)), ('Metallic', metallic), ('Roughness', rough), ('Coat Weight', coat),
                     ('Emission Color', (*color, 1)), ('Emission Strength', glow)):
            b.inputs[k].default_value = v
        return m

    for m in bpy.data.materials:
        n = m.name
        if n.startswith('w204_paint'):
            mat(m, (.33, .345, .365), .75, .3, 1)
        elif 'glass' in n and 'w2042' not in n:
            mat(m, (.012, .014, .018), 0, .12, 1)
        elif n.startswith('w204_black'):
            mat(m, (.02, .02, .022), 0, .45)
        elif n.startswith('w204_chrome'):
            mat(m, (.6, .6, .62), 1, .2)
        elif n.startswith(('w204_taillight', 'w204_lightst', 'w204_chmsl', 'w2042_glass')):
            mat(m, (.32, .007, .009), 0, .2, 1)
        elif n.startswith(('w204_dasleder', 'w204_dashplastioc', 'w204_cloth', 'w204_skinseat', 'w204_leder', 'w204_tepih', 'w204_roof2')):
            mat(m, (.035, .036, .04), 0, .6)
    red = mat(bpy.data.materials.new('r1'), (.80, .022, .018), 0, .4, .6, .35)
    lining = mat(bpy.data.materials.new('r2'), (.30, .012, .012), 0, .5, 0, .25)
    glass = mat(bpy.data.materials.new('r3'), (.50, .016, .014), 0, .2, .5, .3)

    sc.render.engine = 'CYCLES'
    sc.cycles.device = 'CPU'
    sc.cycles.samples = SAMPLES
    sc.cycles.use_denoising = True
    sc.cycles.max_bounces = 4
    sc.view_settings.view_transform = 'Standard'
    sc.view_settings.exposure = -.35
    sc.render.film_transparent = True
    sc.render.resolution_x, sc.render.resolution_y, sc.render.resolution_percentage = W, H, 100
    sc.render.image_settings.file_format = 'PNG'
    sc.render.image_settings.color_mode = 'RGBA'
    sc.world = bpy.data.worlds.new('w')
    sc.world.use_nodes = True
    bg = sc.world.node_tree.nodes['Background']
    bg.inputs[0].default_value = (.85, .88, .93, 1)
    bg.inputs[1].default_value = .5
    for loc, energy, size in (((0, 0, 7), 260, 6), ((6, 3, 4), 420, 4), ((-6, 3, 4), 420, 4)):
        l = bpy.data.lights.new('l', 'AREA')
        l.energy, l.size = energy, size
        o = bpy.data.objects.new('l', l)
        sc.collection.objects.link(o)
        o.location = loc
        o.rotation_euler = (Vector((0, .12, .7)) - Vector(loc)).to_track_quat('-Z', 'Y').to_euler()
    cam = bpy.data.cameras.new('c')
    cam.type, cam.ortho_scale = 'ORTHO', METERS
    co = bpy.data.objects.new('c', cam)
    sc.collection.objects.link(co)
    sc.camera = co
    co.location, co.rotation_euler = (0, .12, 20), (0, 0, math.pi)   # prednji deo gore, leva strana levo

    out = []
    for name in ('closed', 'open'):
        if name == 'open':
            for o, (_, hinge, axis, deg) in moving:
                h = Matrix.Translation(Vector(hinge))
                o.matrix_world = h @ Matrix.Rotation(math.radians(deg), 4, axis) @ h.inverted() @ o.matrix_world
                for s in o.material_slots:
                    n = s.material.name if s.material else ''
                    new = None if 'chrome' in n or 'mirror' in n else glass if 'glass' in n else red if n.startswith('w204_paint') \
                        else lining if n.startswith(('w204_das', 'w204_black')) else None
                    if new:
                        s.link = 'OBJECT'
                        s.material = new
        f = os.path.join(tmp, name + '.png')
        sc.render.filepath = f
        bpy.ops.render.render(write_still=True)
        out.append(f)
    return out


def main():
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    from PIL import Image
    os.makedirs(sys.argv[2], exist_ok=True)
    for f in render(sys.argv[1], tempfile.mkdtemp(prefix='doors_')):
        p = os.path.join(sys.argv[2], os.path.basename(f)[:-4] + '.webp')
        Image.open(f).save(p, 'WEBP', quality=88, method=6)
        print(p, os.path.getsize(p))


if __name__ == '__main__':
    main()

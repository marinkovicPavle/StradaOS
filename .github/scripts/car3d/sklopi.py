"""Sklapa W204 iz delova modela „Mercedes-Benz W204 2007-2014" (Mercedesiarz_2025 / Merc_TV, CC BY 4.0) u jedan .blend.
./cpu.sh --factory-startup --python sklopi.py -- model.glb izlaz.blend"""
import bpy, sys
from mathutils import Matrix
model, out = sys.argv[sys.argv.index('--') + 1:]
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=model)
def part(o):
    while o.parent and ('-material' in o.name or o.name.startswith('Object_')): o = o.parent
    return o.name[5:] if o.name.startswith('w204_') else o.name
KEEP = set('''body_sedan windshield rearglass_sedan roof_sedan fender_L fender_R hood hoodbadgee trunk_sedan headlight_L headlight_R
headlightglass_halogen_L headlightglass_halogen_R taillight_euro_L taillight_euro_R door_FL door_FR door_RL_sedan door_RR_sedan
door_FL.001 door_FR.001 door_RL_sedan.001 door_RR_sedan.001 lajsnaFL lajsnaFR lajsnaRL lajsnaRR doorglass_FL doorglass_FR
doorglass_RL_sedan doorglass_RR_sedan mirror_L mirror_R seat_FL seat_FR seats_R steer dash tubs engbaycrap radsupport radiator
_texture_brak_ccl_diffuse_0001 bumperbar_F bumper_F_a bumper_R_a avant bumper_F_amg bumper_RAMG AMG etk800_exhausttip_L_oval
etk800_exhausttip_R_oval sedan_spoiler_lip_cf wheel_06a_19x9 wheel_06b_19x9 wheel_adg wheel_basic wheel_sport'''.split())
mesh = []
for o in list(bpy.data.objects):
    if o.type != 'MESH': continue
    p, M = part(o), o.matrix_world.copy()
    if p in KEEP: mesh.append((o, p, M))
for o, p, M in mesh: o['part'] = p
for o in list(bpy.data.objects):
    if o.type == 'MESH' and 'part' not in o: bpy.data.objects.remove(o)
for o, p, M in mesh: o.parent = None; o.matrix_world = M
for o in list(bpy.data.objects):
    if o.type != 'MESH': bpy.data.objects.remove(o)
def named(n): return bpy.data.materials.get(n) or bpy.data.materials.new(n)
for o, p, M in mesh:
    for s in o.material_slots:
        if s.material.name.startswith('etk800_glass') and 'headlight' in p: s.material = named('LENS')
        elif p in ('AMG', 'avant') and s.material.name == 'w204_black': s.material = named('GRILLE')
bpy.ops.wm.save_as_mainfile(filepath=out)

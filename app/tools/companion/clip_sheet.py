# Blender headless: render clips straight from a glb onto one contact sheet.
# Usage: Blender -b --factory-startup -P clip_sheet.py -- <glb> <out.png> <clip>:<t1>,<t2>,... ...
# Signed: Kev + claude-opus-5.5, 2026-12-05 · Prior: none (new file) · Context: the fox's Sit and Lie
# clips (Kev: "can you add more animations pal? Like sit, and lay down?"). See README.md. Confidence: 0.75.
import os
import sys
import tempfile

import bpy
import numpy as np
from mathutils import Vector

args = sys.argv[sys.argv.index('--') + 1:]
glb, out, specs = args[0], args[1], args[2:]
bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=glb)
arm = [o for o in bpy.data.objects if o.type == 'ARMATURE'][0]
for o in bpy.data.objects:
    if o.type == 'MESH' and o.name != 'fox':
        o.hide_render = True
sc = bpy.context.scene
sc.render.fps = 24
W, H = 360, 270
sc.render.engine = 'BLENDER_WORKBENCH'
sc.render.resolution_x, sc.render.resolution_y = W, H
sc.display.shading.light = 'STUDIO'
sc.display.shading.color_type = 'SINGLE'
sc.display.shading.single_color = (0.85, 0.85, 0.85)
sc.world = bpy.data.worlds.new('w')
sc.world.color = (0.05, 0.05, 0.06)
bpy.ops.mesh.primitive_plane_add(size=400)
cd = bpy.data.cameras.new('c'); cd.type = 'ORTHO'; cd.ortho_scale = 210
cam = bpy.data.objects.new('cam', cd); sc.collection.objects.link(cam); sc.camera = cam
cam.location = (210, -230, 120)
cam.rotation_euler = (Vector((0, 0, 35)) - cam.location).to_track_quat('-Z', 'Y').to_euler()

rows = []
for spec in specs:
    clip, times = spec.split(':')
    act = bpy.data.actions[clip]
    arm.animation_data.action = act
    if hasattr(arm.animation_data, 'action_slot') and act.slots:
        arm.animation_data.action_slot = act.slots[0]
    row = []
    for t in [float(x) for x in times.split(',')]:
        sc.frame_set(int(round(t * 24)))
        sc.render.filepath = os.path.join(tempfile.gettempdir(), "m1k3_clip_frame.png")
        bpy.ops.render.render(write_still=True)
        img = bpy.data.images.load(sc.render.filepath, check_existing=False)
        px = np.array(img.pixels[:], dtype=np.float32).reshape(H, W, 4)
        bpy.data.images.remove(img)
        row.append(px)
    rows.append(np.concatenate(row, axis=1))
    print("ROW", clip, times)
cols = max(r.shape[1] for r in rows)
rows = [np.pad(r, ((0, 0), (0, cols - r.shape[1]), (0, 0))) for r in rows]
sheet = np.concatenate(rows[::-1], axis=0)  # Blender images are bottom-up
img = bpy.data.images.new('sheet', sheet.shape[1], sheet.shape[0], alpha=True)
img.pixels = sheet.ravel()
img.filepath_raw = out
img.file_format = 'PNG'
img.save()
print("SHEET", out, sheet.shape)

# Blender (4.4) headless: key the fox's Sit and Lie loops on its own rig and export a temp glb.
# Usage: Blender -b --factory-startup -P author_fox_clips.py -- <fox.glb> <out.glb>
# Signed: Kev + claude-opus-5.5, 2026-12-05 · Prior: none (new file) · Context: the fox's Sit and Lie
# clips (Kev: "can you add more animations pal? Like sit, and lay down?"). See README.md. Confidence: 0.75.
import math
import sys

import bpy
from mathutils import Matrix, Vector

glb, out = sys.argv[sys.argv.index('--') + 1:][:2]
FPS, STEP = 24, 2

bpy.ops.wm.read_factory_settings(use_empty=True)
bpy.ops.import_scene.gltf(filepath=glb)
sc = bpy.context.scene
sc.render.fps = FPS
arm = [o for o in bpy.data.objects if o.type == 'ARMATURE'][0]
for a in bpy.data.actions:
    a.use_fake_user = True
Wi = arm.matrix_world.to_3x3().normalized().inverted()


def wa(axis):
    return (Wi @ {'X': Vector((1, 0, 0)), 'Y': Vector((0, 1, 0)), 'Z': Vector((0, 0, 1))}[axis]).normalized()


def wp(p):
    return arm.matrix_world.inverted() @ Vector(p)


def reset():
    for pb in arm.pose.bones:
        pb.matrix_basis = Matrix.Identity(4)
    bpy.context.view_layer.update()


def rot(bone, axis, deg, pivot=None):
    pb = arm.pose.bones[bone]
    p = wp(pivot) if pivot else pb.head.copy()
    R = Matrix.Rotation(math.radians(deg), 4, wa(axis))
    pb.matrix = Matrix.Translation(p) @ R @ Matrix.Translation(-p) @ pb.matrix
    bpy.context.view_layer.update()


def move(bone, dx, dy, dz):
    pb = arm.pose.bones[bone]
    pb.matrix = Matrix.Translation(Wi @ Vector((dx, dy, dz))) @ pb.matrix
    bpy.context.view_layer.update()


def hind(l1, l2, f):
    ops = []
    for s, a, b, c in (("Left", "15", "16", "17"), ("Right", "19", "20", "21")):
        ops += [("rot", f"b_{s}Leg01_0{a}", "X", l1), ("rot", f"b_{s}Leg02_0{b}", "X", l2), ("rot", f"b_{s}Foot01_0{c}", "X", f)]
    return ops


def smooth(t, a, b):
    if t <= a:
        return 0.0
    if t >= b:
        return 1.0
    x = (t - a) / (b - a)
    return x * x * (3 - 2 * x)


def bump(t, up0, up1, down0, down1):
    return smooth(t, up0, up1) - smooth(t, down0, down1)


TILT = 50


def sit_pose(t, length):
    w = 2 * math.pi
    breath = 1.4 * math.sin(w * t / (length / 2))
    sway = 8 * math.sin(w * t / length)
    look = 16 * bump(t, 1.2, 1.9, 3.0, 3.7)
    return [
        ("rot", "b_Hip_01", "X", -TILT, (0, -18, 49)),
        ("rot", "b_RightUpperArm_06", "X", TILT), ("rot", "b_LeftUpperArm_09", "X", TILT),
        ("rot", "b_Neck_04", "X", TILT * 0.75),
        *hind(-30, 130, -85),
        ("rot", "b_Tail01_012", "X", 85), ("rot", "b_Tail02_013", "X", -10),
        ("rot", "b_Tail02_013", "Z", 30 + sway), ("rot", "b_Tail03_014", "Z", 30 + sway),
        ("rot", "b_Spine02_03", "X", breath),
        ("rot", "b_Neck_04", "Z", look),
    ]


def lie_pose(t, length):
    w = 2 * math.pi
    breath = 1.2 * math.sin(w * t / (length / 2))
    nod = -3 * math.sin(w * t / length)
    flick = 14 * bump(t, 3.4, 3.8, 3.9, 4.6)
    return [
        ("move", "b_Root_00", 0, 0, -27),
        ("rot", "b_RightUpperArm_06", "X", -60), ("rot", "b_LeftUpperArm_09", "X", -60),
        ("rot", "b_RightForeArm_07", "X", -25), ("rot", "b_LeftForeArm_010", "X", -25),
        ("rot", "b_RightHand_08", "X", 80), ("rot", "b_LeftHand_011", "X", 80),
        ("rot", "b_Neck_04", "X", -12 + nod),
        *hind(-60, 155, -85),
        ("rot", "b_Tail01_012", "X", 40), ("rot", "b_Tail02_013", "Z", 35), ("rot", "b_Tail03_014", "Z", 40 + flick),
        ("rot", "b_Spine02_03", "X", breath),
    ]


def apply(ops):
    reset()
    for op in ops:
        if op[0] == 'rot':
            rot(op[1], op[2], op[3], op[4] if len(op) > 4 else None)
        else:
            move(*op[1:])


def key_clip(name, pose_fn, seconds):
    arm.animation_data_create()
    act = bpy.data.actions.new(name)
    act.use_fake_user = True
    arm.animation_data.action = act
    frames = int(seconds * FPS)
    last_q = {}
    for f in range(0, frames + 1, STEP):
        # The loop closes: the last frame is the first frame's pose, so it repeats without a jump.
        t = (f % frames) / FPS
        apply(pose_fn(t, seconds))
        for pb in arm.pose.bones:
            q = pb.rotation_quaternion.copy()
            if pb.name in last_q and last_q[pb.name].dot(q) < 0:
                q.negate()
                pb.rotation_quaternion = q
            last_q[pb.name] = q
            for path in ('location', 'rotation_quaternion', 'scale'):
                pb.keyframe_insert(path, frame=f)
    for fc in act.fcurves:
        for k in fc.keyframe_points:
            k.interpolation = 'LINEAR'
    print("KEYED", name, frames, "frames")


key_clip("Sit", sit_pose, 5.0)
key_clip("Lie", lie_pose, 6.0)
reset()
arm.animation_data.action = None

bpy.ops.export_scene.gltf(
    filepath=out,
    export_format='GLB',
    export_animations=True,
    export_animation_mode='ACTIONS',
    export_force_sampling=True,
    export_frame_step=STEP,
    export_optimize_animation_size=False,
    export_optimize_animation_keep_anim_armature=True,
    export_optimize_animation_keep_anim_object=True,
)
print("EXPORTED", out)

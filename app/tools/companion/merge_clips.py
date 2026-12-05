"""Append clips from a Blender export to fox.glb without touching anything else in it.

usage: python3 -I merge_clips.py <fox.glb> <authored.glb> <out.glb> Sit Lie
Checks first that Blender's round trip of an ORIGINAL clip (Survey) matches the original's values,
so the new clips are known to be in the original file's joint space.

Signed: Kev + claude-opus-5.5, 2026-12-05 · Prior: none (new file) · Context: the fox's Sit and Lie clips.
Confidence: 0.8 (the round trip and the byte check are checks that stop the run, not hopes).
"""
import json
import struct
import sys

COMPS = {"SCALAR": 1, "VEC3": 3, "VEC4": 4, "MAT4": 16}


def check(ok, why):
    """An assert that survives python -O: this guards the shipped asset."""
    if not ok:
        raise SystemExit(f"merge_clips: {why}")


def load(path):
    b = open(path, "rb").read()
    check(b[:4] == b"glTF", "bad input")
    n = struct.unpack("<I", b[12:16])[0]
    j = json.loads(b[20 : 20 + n])
    bn = struct.unpack("<I", b[20 + n : 24 + n])[0]
    return j, bytearray(b[28 + n : 28 + n + bn])


def read(j, bin_, ai):
    a = j["accessors"][ai]
    check(a["componentType"] == 5126, "floats only")
    bv = j["bufferViews"][a["bufferView"]]
    c = COMPS[a["type"]]
    off = bv.get("byteOffset", 0) + a.get("byteOffset", 0)
    stride = bv.get("byteStride", c * 4)
    return [struct.unpack_from("<%df" % c, bin_, off + i * stride) for i in range(a["count"])], a["type"]


def channels(j, bin_, anim):
    out = {}
    for ch in anim["channels"]:
        s = anim["samplers"][ch["sampler"]]
        t, _ = read(j, bin_, s["input"])
        v, typ = read(j, bin_, s["output"])
        out[(j["nodes"][ch["target"]["node"]]["name"], ch["target"]["path"])] = ([x[0] for x in t], v, typ, s.get("interpolation", "LINEAR"))
    return out


def sample(times, vals, t):
    if t <= times[0]:
        return vals[0]
    for i in range(1, len(times)):
        if t <= times[i]:
            a = (t - times[i - 1]) / (times[i] - times[i - 1])
            return tuple(x + (y - x) * a for x, y in zip(vals[i - 1], vals[i]))
    return vals[-1]


def round_trip_error(oj, ob, aj, ab, name):
    o = channels(oj, ob, next(a for a in oj["animations"] if a["name"] == name))
    a = channels(aj, ab, next(a for a in aj["animations"] if a["name"] == name))
    worst = 0.0
    for key, (ot, ov, typ, interp) in o.items():
        check(key in a, f"round trip lost channel {key}")
        at, av, _, _ = a[key]
        for t, v in zip(at, av):
            if t > ot[-1] + 1e-4:
                continue
            ref = sample(ot, ov, t) if interp == "LINEAR" else ov[max(i for i, x in enumerate(ot) if x <= t + 1e-6)]
            if typ == "VEC4" and sum(x * y for x, y in zip(ref, v)) < 0:
                v = tuple(-x for x in v)
            worst = max(worst, max(abs(x - y) for x, y in zip(ref, v)))
    return worst, len(o)


def pad4(b, fill):
    while len(b) % 4:
        b += fill
    return b


def main():
    src, authored, out, *names = sys.argv[1:]
    oj, ob = load(src)
    aj, ab = load(authored)
    original_size = len(open(src, "rb").read())
    original_bin = bytes(ob)

    err, n = round_trip_error(oj, ob, aj, ab, "Survey")
    print(f"round trip Survey: {n} channels, worst difference {err:.5f}")
    check(err < 0.02, "Blender's export is not in the original joint space")

    names_in_file = [nd["name"] for nd in oj["nodes"] if "name" in nd]
    check(len(names_in_file) == len(set(names_in_file)), "node names are not unique: bones cannot be matched by name")
    node_by_name = {nd["name"]: i for i, nd in enumerate(oj["nodes"]) if "name" in nd}
    for name in names:
        check(all(a["name"] != name for a in oj["animations"]), f"{name} already in the file")
        src_anim = next(a for a in aj["animations"] if a["name"] == name)
        chans = channels(aj, ab, src_anim)
        anim = {"name": name, "channels": [], "samplers": []}
        for (node, path), (times, vals, typ, interp) in sorted(chans.items()):
            check(node in node_by_name, f"no node {node} in the original")
            # input
            ia = len(oj["accessors"])
            for arr, typ_ in (([(x,) for x in times], "SCALAR"), (vals, typ)):
                pad4(ob, b"\x00")
                off = len(ob)
                flat = [c for row in arr for c in row]
                ob += struct.pack("<%df" % len(flat), *flat)
                oj["bufferViews"].append({"buffer": 0, "byteOffset": off, "byteLength": len(flat) * 4})
                acc = {"bufferView": len(oj["bufferViews"]) - 1, "componentType": 5126, "count": len(arr), "type": typ_}
                if arr is not vals:  # the input (times): the spec requires its min and max
                    acc["min"], acc["max"] = [min(times)], [max(times)]
                oj["accessors"].append(acc)
            anim["samplers"].append({"input": ia, "output": ia + 1, "interpolation": interp})
            anim["channels"].append({"sampler": len(anim["samplers"]) - 1, "target": {"node": node_by_name[node], "path": path}})
        oj["animations"].append(anim)
        print(f"appended {name}: {len(anim['channels'])} channels, {max(chans[next(iter(chans))][0]):.2f} s")

    check(bytes(ob[: len(original_bin)]) == original_bin, "original bytes moved")
    pad4(ob, b"\x00")
    oj["buffers"][0]["byteLength"] = len(ob)
    js = bytearray(json.dumps(oj, separators=(",", ":")).encode())
    pad4(js, b" ")
    total = 12 + 8 + len(js) + 8 + len(ob)
    with open(out, "wb") as f:
        f.write(b"glTF" + struct.pack("<II", 2, total))
        f.write(struct.pack("<I", len(js)) + b"JSON" + js)
        f.write(struct.pack("<I", len(ob)) + b"BIN\x00" + ob)
    print(f"wrote {out}: {total} bytes (was {original_size})")


main()

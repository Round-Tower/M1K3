# The fox's own clips

`composeApp/src/androidMain/assets/companions/fox.glb` is the Khronos sample Fox (model by
PixelMannen, CC0; rig and the Survey / Walk / Run clips by tomkranis, CC BY 4.0) with two
clips of M1K3's own appended: **Sit** and **Lie**, held loops that breathe, keyed on the
same rig. The credit for the rig carries over (`NOTICE`, Settings → Third-party licenses,
`macos/Sources/M1K3Avatar/Companions/ATTRIBUTION.md`).

The new clips are appended to the file. The mesh, materials, skin and the three original
clips are byte for byte what they were, because a full re-export through Blender would
risk the phosphor materials.

## Rebuild

Blender 4.4 (headless), from `app/`:

```bash
B=/Applications/Blender.app/Contents/MacOS/Blender
git show <commit before the clips>:app/composeApp/src/androidMain/assets/companions/fox.glb > /tmp/fox-original.glb
$B -b --factory-startup -P tools/companion/author_fox_clips.py -- /tmp/fox-original.glb /tmp/authored.glb
python3 -I tools/companion/merge_clips.py /tmp/fox-original.glb /tmp/authored.glb \
  composeApp/src/androidMain/assets/companions/fox.glb Sit Lie
$B -b --factory-startup -P tools/companion/clip_sheet.py -- \
  composeApp/src/androidMain/assets/companions/fox.glb /tmp/sheet.png \
  "Survey:0,1,2,3" "Sit:0,1.6,2.5,4.9" "Lie:0,2,4,5.9"
```

- `author_fox_clips.py` poses the rig with world-axis turns about each bone (the poses
  are data at the top of the file), samples the loops at 12 frames a second and exports
  them. The last frame of a loop is its first, so it repeats without a jump.
- `merge_clips.py` first checks Blender's round trip of an ORIGINAL clip (Survey)
  against the file (worst difference 0.00003 on 2026-12-05). A pass means the new clips
  are in the file's own joint space. It then appends the clips, matching bones by name,
  and asserts that every original byte is where it was.
- `clip_sheet.py` renders clips from the finished file itself, one row per clip.

`FoxAssetTest` fails the Android build if the shipped file is missing any clip that
`FoxClip` names.

Signed: Kev + claude-opus-5.5, 2026-12-05
Prior: none (new files)
Context: Kev: "can you add more animations pal? Like sit, and lay down?"
Confidence: 0.75. The round trip and the byte check are measured. How the clips look under the CRT on the phone is still unseen.

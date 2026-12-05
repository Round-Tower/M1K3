# Companion models — attribution

These creatures are other people's work, used under their own licences. M1K3
claims no copyright or trademark in them; only the phosphor treatment and the
pixel face beside them are M1K3's. Keep this file with the models if you
redistribute them.

| Directory | Work | Author(s) | Licence | Source |
|---|---|---|---|---|
| `Fox/`, `PhosphorFox/` (same mesh; PhosphorFox adds M1K3's phosphor shader) | Fox, Khronos glTF Sample Assets | model: PixelMannen · rig + Survey/Walk/Run animations: tomkranis | model [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) · rig/animations [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) | https://github.com/KhronosGroup/glTF-Sample-Assets/tree/main/Models/Fox |
| `Colobus/`, `Gecko/`, `Inkfish/`, `Sparrow/` | Quirky Series — FREE Animals | Quaternius | [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) (credited as courtesy) | https://quaternius.com |

Conversion: each clip was exported to its own USDZ by
`macos/tools/companion-pipeline/export_clips.py` (mesh + texture duplicated per
file; the filename is the clip identity). The conversion adds nothing
copyrightable of ours to the models.

Changed (CC BY 4.0 asks for it to be said): the `Sit` and `Lie` clips in `Fox/`
and `PhosphorFox/` are M1K3's own, keyed on tomkranis's rig in headless Blender
(`app/tools/companion/author_fox_clips.py`) and exported by the same script. The
model and the three original animations are unchanged.

CC BY 4.0 attribution for the Fox rig and animations is carried here, in the
repository `NOTICE`, in the app's Settings → Advanced → Third-party licenses
screen, and in the footer of m1k3.app.

*Signed: Kev + claude-fable-5.1, 2026-09-09, Confidence 0.85 (authors and
licences read off the Khronos sample-asset README and the Quaternius pack as
recorded in site/README.md and the companion-pipeline docs; Kev's catch that
third-party models cannot be our trademarks. Prior: Unknown — new file.)*

*Review: Kev + claude-opus-5.5, 2026-12-05 — the "Changed" note for the fox's Sit and Lie.*

# M1K3's ears: tinyasr on the Pixel 9a, 2026-12-31

**Question:** can tinyasr (Telegram's 32 MB recogniser) write down recordings and hear voice mode, on the phone?
**Answer:** yes for recordings, by a wide margin. For voice mode it is level with the Pixel's own recogniser.

**Speech:** Google's Irish English set (OpenSLR 83, CC BY-SA 4.0): 450 read sentences, 43 minutes, three men. Real voices,
quiet rooms, read aloud: not a kitchen, not a chat, no woman's voice, nobody from Kev's phone. The score is words wrong
over words said, with case, punctuation and digits levelled ("28" is "twenty eight"); "1953" against "nineteen fifty
three" and US spelling still count as mistakes, for everyone.

| Words wrong | 450 clips (Mac) | the same 75 clips |
|---|---|---|
| en-es-it-pt, whole recording | 15.9% | 14.1% |
| en-es-it-pt, live | 15.8% | 14.7% |
| en-ru-uk, whole recording | 14.7% | 13.9% |
| en-ru-uk, live | 14.5% | 13.9% |
| The Pixel's own recogniser, asked to stay offline (en-US) | | 16.3% |

The Pixel's recogniser was fed through `EXTRA_AUDIO_SOURCE` by a throwaway app; at least two of its clips came back with
their first words missing, which may be that app's doing. Read it as level, not as a win. Asked for `en-IE` it answered
error 13: this phone has no offline Irish English.

| Pixel 9a, en-ru-uk, one X4 core | |
|---|---|
| A ten-minute recording | 13.9 s (44 times real time) |
| Short clips, whole | 49 times real time; four threads were no faster |
| Live | 3.3 times real time (about a third of that core while listening); slowest single step 0.37 s |
| Opening the models | 0.34 s |
| Peak memory of the test program | 78 to 82 MB; 184 MB with ten minutes of sound held whole |

Before this a recording was written down by Big at about twice as fast as it was spoken (ADR 0013), so about five minutes for
the same ten. Big was not run on these clips.

**Through the app's own classes** (`EarOnDeviceTest`, a debug build, en-es-it-pt with `low_cpu`, 20.8 s of the same speech, three sentences):
written down whole in 0.48 s; live in 5.7 s of work (3.6 times real time), slowest step 0.48 s; about 1.2 s to open, which
includes unpacking. Voice mode's engine, given the same at a speaker's pace with 0.6 s between sentences, heard all three. One mistake in 35 words ("Foyage"), and a damaged file was refused with the app still running.

**Not measured:** Spanish, Italian, Portuguese; noise; two people talking; battery; any phone but this one.

Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.8 in the numbers, 0.6 that they carry to a
real conversation.

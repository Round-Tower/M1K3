"""Same-prompt MLX baseline for the LiteRT spike (2026-12-17, scratch, not product code).
Python mlx-vlm, not M1K3's Swift path: same Metal kernels family, different host code.
Prints decode/prefill speed, TTFT and MLX's own peak; run under /usr/bin/time -l for the
process's peak memory footprint (what jetsam counts)."""
import sys, time
import mlx.core as mx
from mlx_vlm import load
from mlx_vlm.generate import stream_generate

repo, n_prefill, n_decode = sys.argv[1], int(sys.argv[2]), int(sys.argv[3])
t0 = time.time()
model, processor = load(repo)
load_s = time.time() - t0
tok = processor.tokenizer if hasattr(processor, "tokenizer") else processor
filler = ("The quick brown fox jumps over the lazy dog while the river runs past the old mill. " * 4000)
ids = tok.encode(filler)[: n_prefill - 32]
body = tok.decode(ids)
import os
ask = ("Retell the text above in full detail, sentence by sentence, in at least 600 words."
       if os.environ.get("LONG") == "1" else "Summarise the text above.")  # LONG=1: decode the full budget (12B run)
prompt = tok.apply_chat_template([{"role": "user", "content": body + "\n" + ask}],
                                 tokenize=False, add_generation_prompt=True)
n_prompt = len(tok.encode(prompt))
t1 = time.time(); first = None; n = 0; last = None
for r in stream_generate(model, processor, prompt, max_tokens=n_decode, temperature=0.0):
    if first is None: first = time.time()
    n += 1; last = r
t2 = time.time()
print(f"MLX repo={repo} promptTok={n_prompt} load={load_s:.2f}s ttft={first-t1:.3f}s "
      f"prefill={getattr(last,'prompt_tps',float('nan')):.1f} tok/s decode={getattr(last,'generation_tps',float('nan')):.1f} tok/s "
      f"genTok={n} mlxPeak={mx.get_peak_memory()/1048576:.0f}MB")

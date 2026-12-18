#!/bin/zsh
# Gemma 4 12B (Big): LiteRT-LM 0.20.1 GPU vs MLX (mlx-vlm 0.8.5), same Mac, same token counts. Scratch, 2026-12-17.
# The window sweep's method: wait for an idle GPU, log other heavy processes, discard a warm-up per window.
set -u
here=${0:A:h}
PROBE=$here/probe/.build/release/LiteRTProbe
LMODEL=$here/models/gemma-4-12B-it.litertlm
MDIR=$here/mlx/w/gemma-4-12B-it-4bit
CACHE=/tmp/litert-12b/cache
PY=${PY:?set PY to a venv python with mlx-vlm 0.8.5 (uv venv && uv pip install mlx-vlm==0.8.5)}
OUT=${OUT:-$here/runs-12b}
mkdir -p $CACHE $OUT
gpu() { ioreg -r -d 1 -c IOAccelerator | grep -o -E '"Device Utilization %"=[0-9]+' | head -1 | cut -d= -f2 }
others() { ps -Ao pid,%cpu,command | grep -v "^ *${1:-0} " | grep -E "LiteRTProbe|python|bench|xcodebuild|swift-frontend|M1K3.app/Contents/MacOS/M1K3$" | grep -v -E "grep|bench12b" | awk '$2>5 {print $1"@"$2"%:"substr($3,length($3)-40)}' | tr '\n' ' ' }
idle() { local waited=0 g=$(gpu); while (( g >= 15 && waited < 120 )); do sleep 3; waited=$((waited+3)); g=$(gpu); done; echo "gpuBefore=${g}% waited=${waited}s others=[$(others)]" }
litert() { # prefill kv tag
  local f="$OUT/litert-p$1-kv$2-$3.txt"
  echo "$(date +%T) LiteRT p=$1 kv=$2 $3 $(idle)"
  "$PROBE" bench --model "$LMODEL" --backend gpu --prefill "$1" --decode 256 --kv "$2" --cache "$CACHE" > "$f" 2>&1
  echo "exit=$?" >> "$f"; grep -E "^(BENCH|MEM end|ERROR)" "$f" | sed "s/^/  /"; sleep 4
}
mlx() { # prefill tag
  local f="$OUT/mlx-p$1-$2.txt"
  echo "$(date +%T) MLX p=$1 $2 $(idle)"
  # Straight from a venv: under `uv run`, /usr/bin/time measures uv's footprint, not Python's. LONG=1 asks for a
  # long answer so MLX decodes the full 256 tokens, as LiteRT's benchmark does.
  ( cd /tmp && LONG=1 /usr/bin/time -l "$PY" -I "$here/mlx/bench_mlx.py" "$MDIR" "$1" 256 ) > "$f" 2>&1
  echo "exit=$?" >> "$f"; grep -E "^MLX|peak memory footprint|maximum resident" "$f" | sed "s/^/  /"; sleep 4
}
for spec in ${=LSPECS:-1024:4096 1024:16384 4096:16384 1024:32000}; do
  p=${spec%%:*}; kv=${spec##*:}
  for t in warmup r1 r2; do litert $p $kv $t; done
done
for p in ${=MSPECS:-1024 4096}; do for t in warmup r1 r2; do mlx $p $t; done; done
echo "$(date +%T) done"

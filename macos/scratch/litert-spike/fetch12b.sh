#!/bin/zsh
# Pinned fetch of Gemma 4 12B for the LiteRT-vs-MLX Big comparison (scratch only, 2026-12-17).
# LiteRT: litert-community rev read from the HF API today. MLX: the exact pin in PinnedWeights.swift.
# Plain curl into scratch folders; never the app's model store, never `hf download`.
set -u
here=${0:A:h}
sha() { shasum -a 256 "$1" | cut -d' ' -f1 }
fetch() { # url out sha256
  curl -sSfL --retry 4 --retry-delay 5 -C - -o "$2.part" "$1" || { echo "FAIL curl $2"; return 1; }
  if [[ "$(sha "$2.part")" == "$3" ]]; then mv "$2.part" "$2"; echo "$(date +%T) OK $2 $(stat -f%z "$2")"
  else echo "FAIL sha $2"; return 1; fi
}
litert() {
  fetch "https://huggingface.co/litert-community/gemma-4-12B-it-litert-lm/resolve/b1a0eaf69dc0e624ba7372a3e9a83d75f08a449d/gemma-4-12B-it.litertlm" \
    "$here/models/gemma-4-12B-it.litertlm" 58fd31b778ca2c21c80d634fb34fc5a89d11d563a38dfd3cbf1b40dbf252a8b6
}
mlx() {
  local d="$here/mlx/w/gemma-4-12B-it-4bit" base="https://huggingface.co/mlx-community/gemma-4-12B-it-4bit/resolve/73bcf09092aa277861d5a191b989b666f7f32e8f"
  mkdir -p "$d"
  local -A pins=(
    config.json fbc1c1cb48ed86ec98482b2d41f5a03d3991aba74b7c29a93d430761e6518a38
    generation_config.json a8349d9bd64cc5841297fcb5002f0fdc4749c473c8f1b10ea337f9ce4ee7014e
    model-00001-of-00002.safetensors 0d58feed0c98a69c07317b4481aeae5ab2785f12a496ea96ab24c4842808de78
    model-00002-of-00002.safetensors 5b00a1bcb596ce6e827b4cdea6ecf2a0f35bb01306eb87c1ea4b3bcde36c7755
    model.safetensors.index.json 9ac99e7a6cf3e4d40eb8df01644fe9c04036ace94f3389df35db9d9449758516
    processor_config.json 016a1db9c4f41ea0c61919c46855ea5e7c45c6e4ae4bfbedfb5b6bed79a2fe92
    tokenizer.json cc8d3a0ce36466ccc1278bf987df5f71db1719b9ca6b4118264f45cb627bfe0f
    tokenizer_config.json fc1384a911d2c9860ac07bc3ceafff20bff26695991744b7dbe5e1e4522bfa57
  )
  for f in ${(k)pins}; do fetch "$base/$f" "$d/$f" "${pins[$f]}" || return 1; done
  # The app heals the stale snapshot template with Google's canonical one before pinning; do the same.
  cp "$here/../../Sources/M1K3MLX/Resources/gemma4-chat-template-canonical.jinja" "$d/chat_template.jinja"
  [[ "$(sha "$d/chat_template.jinja")" == ae53464bf3be25802b3a5b37def7fd89667067d7577049b3b2d74c4d8de4c6d4 ]] && echo "$(date +%T) OK template" || echo "FAIL template"
}
echo "$(date +%T) start"
litert & mlx & wait
echo "$(date +%T) done"

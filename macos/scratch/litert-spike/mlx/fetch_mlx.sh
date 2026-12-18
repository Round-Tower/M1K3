#!/bin/zsh
# Pinned plain-HTTP fetch of two mlx-community Gemma 4 repos into local folders (scratch only).
set -u
get() { # repo rev dir
  mkdir -p "$3"
  for f in chat_template.jinja config.json generation_config.json model.safetensors model.safetensors.index.json processor_config.json tokenizer.json tokenizer_config.json; do
    curl -sSfL --retry 4 --retry-delay 5 -C - -o "$3/$f" "https://huggingface.co/$1/resolve/$2/$f" || { echo "FAIL $1 $f"; return 1; }
  done
  echo "$(date +%T) OK $1 $(du -sh $3 | cut -f1)"
}
get mlx-community/gemma-4-e2b-it-4bit 238767527555cb75a05732a84dff5d6ba0dd6809 w/gemma-4-e2b-it-4bit
get mlx-community/gemma-4-e4b-it-4bit 475b9088d29754a3379866cf5aeb6b41acd313c2 w/gemma-4-e4b-it-4bit
echo done

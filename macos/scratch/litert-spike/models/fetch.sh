#!/bin/zsh
# Pinned fetch of the Gemma 4 LiteRT bundles (revisions read from the HF API on 2026-12-17).
set -u
fetch() { # repo rev file sha256
  local url="https://huggingface.co/$1/resolve/$2/$3"
  echo "$(date +%T) start $3"
  curl -sSfL --retry 4 --retry-delay 5 -C - -o "$3.part" "$url" || { echo "FAIL curl $3"; return 1; }
  local got=$(shasum -a 256 "$3.part" | cut -d' ' -f1)
  if [[ "$got" == "$4" ]]; then mv "$3.part" "$3"; echo "$(date +%T) OK $3 $(stat -f%z "$3")"; else echo "FAIL sha $3 got $got"; return 1; fi
}
fetch litert-community/gemma-4-E2B-it-litert-lm ee5aff3ceb300961612fa38b314dd4ff8dfabea0 gemma-4-E2B-it.litertlm 3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415
fetch litert-community/gemma-4-E4B-it-litert-lm 80a37bb066c198b9464c839124b8541c33d5463f gemma-4-E4B-it.litertlm 5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d
echo "$(date +%T) done"

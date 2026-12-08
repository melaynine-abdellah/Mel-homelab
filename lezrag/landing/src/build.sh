#!/bin/sh
# Builds ../world.js from main.src.js: the three scenes and the smooth scroll, with three.js and Lenis bundled in,
# minified, as one classic script. Needs three@0.187.0, lenis@1 and esbuild; pass the folder whose node_modules has
# them (default: this folder).
set -e
cd "$(dirname "$0")"
MODS="${1:-.}/node_modules"
NODE_PATH="$MODS" "$MODS/.bin/esbuild" main.src.js --bundle --minify --format=iife --target=es2020 \
  --banner:js="/* Lezrag landing: the 3D scenes and smooth scroll. Built from src/; three.js and Lenis (MIT) bundled in. */" \
  --outfile=../world.js

#!/bin/sh
# Puts the phone recordings in a phone frame.
#   phone/clean-<name>.mp4 (842x1920, no frame) -> videos/<name>.mp4 and ../docs/assets/previews/<name>.gif
# The GIF has a transparent outside, so it sits on GitHub's light and dark pages alike.
# Usage: sh frame-phone.sh phone-servers:3.5 phone-lezrag:2.5 phone-call:2.5   (name:speed-up of the GIF)
set -e
cd "$(dirname "$0")"
mkdir -p phone/.frame
for item in "$@"; do
  name=${item%%:*}; speed=${item#*:}
  src=phone/clean-$name.mp4
  # video: frame drawn at full size, on GitHub's dark background
  set -- $(node phone-frame.mjs 842 1920 phone/.frame/v.png)
  ffmpeg -loglevel error -y -i "$src" -i phone/.frame/v.png -filter_complex \
    "color=c=0x0d1117:s=16x16:r=30[bg];[bg][1]scale2ref[bg2][f];[bg2][0]overlay=$1:$2:shortest=1[v1];[v1][f]overlay=0:0,pad=ceil(iw/2)*2:ceil(ih/2)*2:color=0x0d1117,format=yuv420p[v]" \
    -map "[v]" -c:v libx264 -crf 20 -preset slow -movflags +faststart "videos/$name.mp4"
  # GIF: 320 px wide screen, sped up, transparent around the phone
  set -- $(node phone-frame.mjs 320 729 phone/.frame/g.png)
  ffmpeg -loglevel error -y -i "$src" -i phone/.frame/g.png -filter_complex \
    "[0]setpts=PTS/$speed,fps=10,scale=320:729:flags=lanczos,format=rgba[s];color=c=black@0:s=16x16:r=10,format=rgba[bg];[bg][1]scale2ref[bg2][f];[bg2][s]overlay=$1:$2:shortest=1[v1];[v1][f]overlay=0:0,split[a][b];[a]palettegen=max_colors=96:stats_mode=diff:reserve_transparent=1[p];[b][p]paletteuse=dither=bayer:bayer_scale=4:diff_mode=rectangle:alpha_threshold=128" \
    "../docs/assets/previews/$name.gif"
  # ffmpeg can't skip unchanged pixels once the GIF has transparency; gifsicle can (brew install gifsicle)
  command -v gifsicle >/dev/null && gifsicle -b -O3 "../docs/assets/previews/$name.gif"
  echo "$name: $(du -h "videos/$name.mp4" | cut -f1) video, $(du -h "../docs/assets/previews/$name.gif" | cut -f1) GIF"
done

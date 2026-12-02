#!/usr/bin/env bash
# Crop the two source scenes (scenes/*.jpg) into the exact viewfinder aspects the app renders.
# Requires ImageMagick (convert). Run from this directory: bash prepare.sh
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p crops
convert scenes/landscape.jpg -gravity center -crop 1376x620+0+0 +repage -resize 1830x824! -quality 88 crops/lake-land.jpg
convert scenes/landscape.jpg -gravity center -crop 346x768+0+0 +repage -resize 824x1830! -quality 88 crops/lake-port.jpg
convert scenes/portrait.jpg  -gravity center -crop 619x1376+0+0 +repage -resize 824x1830! -quality 88 crops/hiker-port.jpg
convert crops/lake-port.jpg  -gravity center -crop 20%x20%+0+0 +repage -resize 824x1830! -quality 88 crops/lake-zoom.jpg
convert scenes/landscape.jpg -gravity center -crop 1376x774+0+0 +repage -resize 640x360! -quality 88 crops/lake-mini.jpg
convert scenes/portrait.jpg  -gravity center -crop 768x432+0+0 +repage -resize 640x360! -quality 88 crops/hiker-mini.jpg
convert crops/lake-zoom.jpg  -gravity center -crop 824x464+0+0 +repage -resize 640x360! -quality 88 crops/lake-zoom-mini.jpg
convert crops/lake-port.jpg  -modulate 100,148,100 -quality 88 crops/lake-vivid.jpg
convert scenes/landscape.jpg -gravity center -crop 1376x735+0+0 +repage -resize 1542x824! -quality 88 crops/lake-center.jpg
echo "crops ready"

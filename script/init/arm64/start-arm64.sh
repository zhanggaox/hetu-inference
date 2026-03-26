#!/bin/sh
set -eu

BASE_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
IMAGE_NAME="hetu-inference:arm64-cuda12.6"
CONTAINER_NAME="inference"

echo "baseDir: [${BASE_DIR}]"

# Check L4T version to select compatible base image
BASE_IMAGE="nvcr.io/nvidia/l4t-jetpack:r36.4.0" # Default to new
HOST_LIB_DIR="/usr/lib/aarch64-linux-gnu/nvidia" # Default for R36
if [ -f /etc/nv_tegra_release ]; then
    echo "Host L4T Version:"
    cat /etc/nv_tegra_release
    if grep -q "R35" /etc/nv_tegra_release; then
        echo "Detected JetPack 5 (L4T R35). Switching to r35.4.1 base image and 'tegra' libs."
        BASE_IMAGE="nvcr.io/nvidia/l4t-jetpack:r35.4.1"
        HOST_LIB_DIR="/usr/lib/aarch64-linux-gnu/tegra"
    elif grep -q "R36" /etc/nv_tegra_release; then
        echo "Detected JetPack 6 (L4T R36). Using r36.4.0 base image and 'nvidia' libs."
        BASE_IMAGE="nvcr.io/nvidia/l4t-jetpack:r36.4.0"
        HOST_LIB_DIR="/usr/lib/aarch64-linux-gnu/nvidia"
    fi
else
    echo "WARNING: /etc/nv_tegra_release not found. Assuming compatible host or default r36.4.0."
fi

# build
docker build --no-cache --progress=plain \
  --build-arg BASE_IMAGE="${BASE_IMAGE}" \
  -t "${IMAGE_NAME}" \
  -f "${BASE_DIR}/Dockerfile.arm64" "${BASE_DIR}"

# restart container
if docker ps -a --format '{{.Names}}' | grep -qx "$CONTAINER_NAME"; then
  docker rm -f "$CONTAINER_NAME" >/dev/null 2>&1 || true
fi

# run (Jetson/Orin 上用 --runtime=nvidia)
docker run -d \
  --name "$CONTAINER_NAME" \
  --runtime=nvidia \
  --restart=always \
  -e NVIDIA_VISIBLE_DEVICES=all \
  -e NVIDIA_DRIVER_CAPABILITIES=compute,utility,video,graphics \
  -e SPRING_CONFIG_LOCATION="file:/config/" \
  -e SPRING_PROFILES_ACTIVE="prod" \
  -p 8880:8880 \
  -v "${BASE_DIR}/config:/config:ro" \
  -v "${BASE_DIR}/logs:/home/hetu/inference/service/hetu-inference/logs" \
  -v "${BASE_DIR}/image-temp-dir:/home/hetu/inference/service/hetu-inference/image-temp-dir" \
  -v "${BASE_DIR}/resource/models:/home/hetu/inference/service/hetu-inference/resource/models" \
  -v "${BASE_DIR}/resource/plugins:/home/hetu/inference/service/hetu-inference/resource/plugins" \
  "$IMAGE_NAME"

echo "[OK] started: $CONTAINER_NAME"

docker logs -f --tail 100 inference
#!/bin/bash
set -eu

# ==============================================================================
# Usage: ./build_jni_local.sh <SOURCE_ROOT> <WHL_PATH> [OUTPUT_DIR]
# Example:
#   ./build_jni_local.sh /home/hetu/inference/onnxruntime-v1.23.0 ./onnxruntime_gpu-1.23.0-cp310-cp310-linux_aarch64.whl ./output
# ==============================================================================

if [ "$#" -lt 2 ]; then
    echo "Usage: $0 <SOURCE_ROOT> <WHL_PATH> [OUTPUT_DIR]"
    echo "  SOURCE_ROOT: Path to extracted onnxruntime source code (e.g., onnxruntime-v1.23.0)"
    echo "  WHL_PATH:    Path to onnxruntime_gpu python wheel (.whl)"
    echo "  OUTPUT_DIR:  (Optional) Directory to save compiled libs (default: ./build_output)"
    exit 1
fi

SOURCE_ROOT="$(realpath "$1")"
WHL_PATH="$(realpath "$2")"
OUTPUT_DIR="${3:-"./build_output"}"
OUTPUT_DIR="$(realpath -m "$OUTPUT_DIR")"

echo "=== Configuration ==="
echo "SOURCE_ROOT: $SOURCE_ROOT"
echo "WHL_PATH:    $WHL_PATH"
echo "OUTPUT_DIR:  $OUTPUT_DIR"
echo "====================="

# Check requirements
if [ ! -d "$SOURCE_ROOT" ]; then
    echo "Error: Source directory '$SOURCE_ROOT' does not exist."
    exit 1
fi
if [ ! -f "$WHL_PATH" ]; then
    echo "Error: Wheel file '$WHL_PATH' does not exist."
    exit 1
fi

# Check JAVA_HOME / javac
if [ -n "${JAVA_HOME:-}" ]; then
    echo "Using provided JAVA_HOME: $JAVA_HOME"
    if [ ! -x "$JAVA_HOME/bin/javac" ]; then
        echo "Error: \$JAVA_HOME/bin/javac not found or not executable at: $JAVA_HOME/bin/javac"
        exit 1
    fi
    JAVAC_CMD="$JAVA_HOME/bin/javac"
else
    if ! command -v javac >/dev/null 2>&1; then
        echo "Error: 'javac' command not found."
        echo "Please install a JDK (e.g., 'apt-get install openjdk-17-jdk-headless') or set JAVA_HOME variable."
        exit 1
    fi
    JAVAC_CMD="javac"
    # Try to derive JAVA_HOME for include paths
    _javac_path="$(readlink -f "$(command -v javac)")"
    JAVA_HOME="$(dirname "$(dirname "$_javac_path")")"
    echo "Detected JAVA_HOME: $JAVA_HOME"
fi

if [ ! -d "$JAVA_HOME/include" ]; then
     echo "Error: Header files not found at $JAVA_HOME/include. Is this a full JDK or just a JRE?"
     exit 1
fi


# Prepare directories
WORK_DIR="$(mktemp -d)"
echo "Working directory: $WORK_DIR"
mkdir -p "$OUTPUT_DIR"

cleanup() {
    echo "Cleaning up..."
    rm -rf "$WORK_DIR"
}
trap cleanup EXIT

# 1. Extract libs from Wheel
echo "--> [1/5] Extracting libraries from Wheel..."
unzip -q "$WHL_PATH" -d "$WORK_DIR/whl_content"
CAPIDIR="$(find "$WORK_DIR/whl_content" -type d -path '*/onnxruntime/capi' | head -n 1)"

if [ -z "$CAPIDIR" ]; then
    echo "Error: Could not find 'onnxruntime/capi' in extracted wheel."
    exit 1
fi

cp -v "$CAPIDIR"/libonnxruntime.so* "$OUTPUT_DIR/"
# Copy providers (CUDA, TensorRT, etc.) if they exist
find "$CAPIDIR" -name "libonnxruntime_providers_*.so*" -exec cp -v {} "$OUTPUT_DIR/" \;

# Create symlinks in output dir for linking
cd "$OUTPUT_DIR"
CORE_LIB="$(ls -1 libonnxruntime.so.* | head -n 1)"
if [ -n "$CORE_LIB" ]; then
    ln -sf "$CORE_LIB" libonnxruntime.so
    echo "Mapped libonnxruntime.so -> $CORE_LIB"
else
    echo "Warning: Only found libonnxruntime.so (no version suffix), assuming it is the core lib."
fi
cd - > /dev/null

# 2. Prepare onnxruntime_config.h
echo "--> [2/5] Preparing onnxruntime_config.h..."
INCLUDE_DIR="$SOURCE_ROOT/include"
NATIVE_SRC_DIR="$SOURCE_ROOT/java/src/main/native"
mkdir -p "$INCLUDE_DIR"

# Try extract from wheel headers first
if unzip -l "$WHL_PATH" | grep -q "onnxruntime/capi/include/onnxruntime_config.h"; then
    echo "Extracting onnxruntime_config.h from wheel..."
    unzip -p "$WHL_PATH" onnxruntime/capi/include/onnxruntime_config.h > "$INCLUDE_DIR/onnxruntime_config.h"
else
    echo "Generating minimal onnxruntime_config.h..."
    cat > "$INCLUDE_DIR/onnxruntime_config.h" <<EOF
#pragma once
#define ORT_VERSION "1.23.0"
#define ORT_VERSION_MAJOR 1
#define ORT_VERSION_MINOR 23
#define ORT_VERSION_PATCH 0
#define ORT_GIT_COMMIT_ID "custom"
#define ORT_BUILD_INFO "custom"

#ifndef USE_CUDA
#define USE_CUDA 1
#endif
#ifndef USE_TENSORRT
#define USE_TENSORRT 1
#endif
EOF
fi
# Copy to native src dir for JNI compilation
cp -v "$INCLUDE_DIR/onnxruntime_config.h" "$NATIVE_SRC_DIR/"

# 3. Generate JNI Headers
echo "--> [3/5] Generating JNI Headers..."
JAVA_SRC_DIR="$SOURCE_ROOT/java/src/main/java"
JNI_BUILD_DIR="$WORK_DIR/jni"
mkdir -p "$JNI_BUILD_DIR/include" "$JNI_BUILD_DIR/classes"


# 3. Generate JNI Headers
echo "--> [3/5] Generating JNI Headers..."
JAVA_SRC_DIR="$SOURCE_ROOT/java/src/main/java"
JNI_BUILD_DIR="$WORK_DIR/jni"
mkdir -p "$JNI_BUILD_DIR/include" "$JNI_BUILD_DIR/classes"

# 3. Generate JNI Headers
echo "--> [3/5] Generating JNI Headers..."
JAVA_SRC_DIR="$SOURCE_ROOT/java/src/main/java"
JVM_SRC_DIR="$SOURCE_ROOT/java/src/main/jvm"
JNI_BUILD_DIR="$WORK_DIR/jni"
mkdir -p "$JNI_BUILD_DIR/include" "$JNI_BUILD_DIR/classes"

echo "Collecting source files..."
# 1. Standard sources
find "$JAVA_SRC_DIR" -name "*.java" > "$JNI_BUILD_DIR/java_files_list.txt"

# 2. Add JVM-specific sources (e.g. Fp16Conversions in newer ORT versions)
if [ -d "$JVM_SRC_DIR" ]; then
    echo "Adding JVM specific sources from $JVM_SRC_DIR..."
    find "$JVM_SRC_DIR" -name "*.java" >> "$JNI_BUILD_DIR/java_files_list.txt"
fi

# 3. Check for Fp16Conversions if not found in JVM source (fallback, though unlikely if JVM dir exists)
if ! grep -q "Fp16Conversions.java" "$JNI_BUILD_DIR/java_files_list.txt"; then
     # Try to find it elsewhere but exclude android
     EXTRA_FP16="$(find "$SOURCE_ROOT/java" -name "Fp16Conversions.java" | grep -v "android" | head -n 1 || true)"
     if [ -n "$EXTRA_FP16" ]; then
         echo "Adding extra source: $EXTRA_FP16"
         echo "$EXTRA_FP16" >> "$JNI_BUILD_DIR/java_files_list.txt"
     fi
fi

# FILTER OUT TESTS just in case any slipped in (though we are looking in src/main only mostly)
# But wait, step 2 might pull in stuff? No, src/main/jvm should be fine.
# The previous valid error was finding files in src/test/java because I did `find $SOURCE_ROOT/java`.
# Now I am being specific: `java/src/main/java` and `java/src/main/jvm`.

SRC_COUNT=$(wc -l < "$JNI_BUILD_DIR/java_files_list.txt")
echo "Compiling $SRC_COUNT Java files..."

if [ "$SRC_COUNT" -eq 0 ]; then
    echo "Error: No Java source files found!"
    exit 1
fi

"$JAVAC_CMD" -d "$JNI_BUILD_DIR/classes" -h "$JNI_BUILD_DIR/include" @"$JNI_BUILD_DIR/java_files_list.txt"



# 4. Compile JNI Library
echo "--> [4/5] Compiling JNI Library..."
CUDA_HOME="/usr/local/cuda"

# Collect C files, excluding Training related ones
C_FILES=$(find "$NATIVE_SRC_DIR" -maxdepth 1 -name "*.c" ! -name "*Training*")

# Compile each file
for cfile in $C_FILES; do
    echo "Compiling $cfile ..."
    objname="$(basename "${cfile%.c}").o"
    gcc -O2 -fPIC \
      -I"$JAVA_HOME/include" -I"$JAVA_HOME/include/linux" \
      -I"$NATIVE_SRC_DIR" \
      -I"$INCLUDE_DIR" \
      -I"$SOURCE_ROOT/include/onnxruntime/core/session" \
      -I"$SOURCE_ROOT" \
      -I"$JNI_BUILD_DIR/include" \
      -I"$CUDA_HOME/include" \
      -DUSE_CUDA=1 -DUSE_TENSORRT=1 -DORT_USE_CUDA=1 \
      -c "$cfile" -o "$JNI_BUILD_DIR/$objname"
done

# Link
gcc -shared -o "$OUTPUT_DIR/libonnxruntime4j_jni.so" \
  "$JNI_BUILD_DIR"/*.o \
  -L"$OUTPUT_DIR" -lonnxruntime \
  -L"$CUDA_HOME/lib64" -lcudart \
  -Wl,-rpath,'$ORIGIN' \
  -ldl -lpthread


echo "Library created at: $OUTPUT_DIR/libonnxruntime4j_jni.so"

# 5. Verify
echo "--> [5/5] Verifying..."
if strings "$OUTPUT_DIR/libonnxruntime4j_jni.so" | grep -F "not compiled with CUDA support" >/dev/null; then
    echo "[FAIL] Generated library DOES NOT support CUDA (stub check failed)!"
    exit 1
else
    echo "[PASS] JNI Stub check passed (CUDA support enabled)."
fi

echo "=== Build Complete ==="
echo "Output files in: $OUTPUT_DIR"
ls -lh "$OUTPUT_DIR"

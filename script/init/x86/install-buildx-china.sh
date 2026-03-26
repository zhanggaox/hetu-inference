#!/bin/bash

echo "=== 本地 Docker Buildx 安装脚本 ==="

# 设置变量
BUILDX_SOURCE="/home/hetu/inference/service/hetu-inference/buildx-v0.29.1.linux-amd64"
INSTALL_DIR="$HOME/.docker/cli-plugins"
BUILDX_DEST="$INSTALL_DIR/docker-buildx"

# 检查源文件是否存在
echo "检查 buildx 文件..."
if [ ! -f "$BUILDX_SOURCE" ]; then
    echo "❌ 错误: 找不到 buildx 文件: $BUILDX_SOURCE"
    echo "请检查文件路径是否正确"
    exit 1
fi

echo "✅ 找到 buildx 文件: $BUILDX_SOURCE"

# 检查文件类型
echo "检查文件类型..."
file_type=$(file "$BUILDX_SOURCE")
echo "文件类型: $file_type"

if echo "$file_type" | grep -q "ELF.*executable"; then
    echo "✅ 文件格式正确 (ELF 可执行文件)"
else
    echo "⚠️  警告: 文件可能不是有效的二进制可执行文件"
    echo "但仍继续安装..."
fi

# 创建安装目录
echo "创建安装目录: $INSTALL_DIR"
mkdir -p "$INSTALL_DIR"

# 备份旧版本（如果存在）
if [ -f "$BUILDX_DEST" ]; then
    backup_file="$BUILDX_DEST.backup.$(date +%Y%m%d_%H%M%S)"
    echo "备份旧版本: $backup_file"
    mv "$BUILDX_DEST" "$backup_file"
fi

# 复制文件
echo "安装 buildx 到: $BUILDX_DEST"
cp "$BUILDX_SOURCE" "$BUILDX_DEST"

# 设置执行权限
echo "设置执行权限..."
chmod +x "$BUILDX_DEST"

# 验证安装
echo "验证安装..."
if "$BUILDX_DEST" version >/dev/null 2>&1; then
    echo "✅ Buildx 安装成功!"
    echo "版本信息:"
    "$BUILDX_DEST" version
else
    echo "❌ Buildx 安装验证失败"
    echo "可能的原因:"
    echo "1. 文件损坏"
    echo "2. 架构不匹配"
    echo "3. 权限问题"
    exit 1
fi

# 配置 buildx
echo "配置 buildx..."
if docker buildx create --name mybuilder --use >/dev/null 2>&1; then
    echo "✅ 创建构建器成功"
else
    echo "⚠️  创建构建器失败，可能已存在"
fi

if docker buildx inspect --bootstrap >/dev/null 2>&1; then
    echo "✅ 启动构建器成功"
else
    echo "⚠️  启动构建器失败"
fi

echo "=== 安装完成 ==="
echo "Buildx 已成功安装到: $BUILDX_DEST"
echo ""
echo "使用说明:"
echo "1. 查看版本: docker buildx version"
echo "2. 查看构建器: docker buildx ls"
echo "3. 构建镜像: docker buildx build -t your-image ."
echo "4. 多平台构建: docker buildx build --platform linux/amd64,linux/arm64 -t your-image ."
#!/bin/bash
# fix-scripts.sh

echo "修复脚本文件格式..."

# 修复所有 .sh 文件
for file in *.sh; do
    if [ -f "$file" ]; then
        echo "修复: $file"
        sed -i 's/\r$//' "$file"
        chmod +x "$file"
    fi
done

echo "修复完成！"

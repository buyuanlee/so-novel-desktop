#!/bin/bash
set -euo pipefail

ARCH="${1:-arm64}"
PROJECT_ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
JRE_VERSION="21.0.8+9"
JRE_FILE="jre-${JRE_VERSION}-macos_${ARCH}.tar.gz"
JRE_DIR="jdk-${JRE_VERSION}-jre"

if [ "$ARCH" = "arm64" ]; then
  ARCH_ALIAS="aarch64"
elif [ "$ARCH" = "x64" ]; then
  ARCH_ALIAS="x64"
else
  echo "不支持的架构: $ARCH (可选: arm64 | x64)"
  exit 1
fi

JRE_URL="https://github.com/adoptium/temurin21-binaries/releases/download/jdk-21.0.8%2B9/OpenJDK21U-jre_${ARCH_ALIAS}_mac_hotspot_21.0.8_9.tar.gz"

echo "1) 编译打包 Java 后端内核..."
cd "$PROJECT_ROOT"
if [ -d "/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home" ]; then
  export JAVA_HOME="/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home"
fi
mvn clean package -P"macos-${ARCH}" -Dmaven.test.skip=true

echo "2) 准备 Tauri 资源目录..."
RES_DIR="$PROJECT_ROOT/desktop/src-tauri/resources"
mkdir -p "$RES_DIR"
cp "$PROJECT_ROOT/target/app-jar-with-dependencies.jar" "$RES_DIR/app.jar"
cp "$PROJECT_ROOT/bundle/config.ini" "$RES_DIR/config.ini"
rm -rf "$RES_DIR/rules"
cp -r "$PROJECT_ROOT/bundle/rules" "$RES_DIR/rules"

if [ ! -f "$PROJECT_ROOT/bundle/$JRE_FILE" ]; then
  echo "下载 Temurin JRE 21 ($ARCH_ALIAS)..."
  curl --retry 3 -C - -L -o "$PROJECT_ROOT/bundle/$JRE_FILE" "$JRE_URL"
fi

rm -rf "$RES_DIR/runtime" "$RES_DIR/$JRE_DIR" "$PROJECT_ROOT/desktop/src-tauri/target/release/resources"
tar -xzf "$PROJECT_ROOT/bundle/$JRE_FILE" -C "$RES_DIR"
mv "$RES_DIR/$JRE_DIR" "$RES_DIR/runtime"
chmod -R u+w "$RES_DIR"

echo "3) 构建前端并打包 macOS .app / .dmg..."
cd "$PROJECT_ROOT/desktop"
npm ci || npm install
CI=false npx tauri build

echo "✅ 构建完成，产物位于: $PROJECT_ROOT/desktop/src-tauri/target/release/bundle/"

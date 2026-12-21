#!/usr/bin/env bash
# 在本机（Windows Git Bash）执行：一次 SSH 会话把产物送到服务器并运行部署脚本。
# 用法：
#   bash docker/deploy-from-windows.sh              # 上传 jar + 前端 + 配置后部署
#   SKIP_JAR=1 bash docker/deploy-from-windows.sh   # 服务器上已有最新 app.jar 时跳过 100MB 传输
set -euo pipefail

HOST=${HOST:-root@111.230.151.168}
DEST=${DEST:-/usr/medkg}
ROOT=$(cd "$(dirname "$0")/.." && pwd)

STAGE=$(mktemp -d)
trap 'rm -rf "$STAGE"' EXIT

cp "$ROOT/docker/compose.yaml" "$ROOT/docker/Dockerfile" "$ROOT/docker/site.conf" \
   "$ROOT/docker/medkg.locations.conf" "$ROOT/docker/deploy-server.sh" "$STAGE/"
cp -r "$ROOT/medkg-web/dist" "$STAGE/web"
cp -r "$ROOT/medkg-vue3/dist" "$STAGE/admin"
cp -r "$ROOT/collectors" "$STAGE/collectors"
if [ "${SKIP_JAR:-0}" != "1" ]; then
    cp "$ROOT/medkg-admin/target/medkg-admin.jar" "$STAGE/app.jar"
fi

echo "打包上传到 $HOST:$DEST ..."
tar -czf - -C "$STAGE" . | ssh "$HOST" "mkdir -p '$DEST' && tar -xzf - -C '$DEST' && cd '$DEST' && bash deploy-server.sh"

#!/usr/bin/env bash
# medkg 服务器端部署脚本，在服务器的 /usr/medkg 目录执行。
# 只做三件事：校验产物、构建并启动 compose、把 /medkg 路由接入宿主 Nginx。
set -euo pipefail

APP_DIR=${APP_DIR:-/usr/medkg}
SITE_HOST=${SITE_HOST:-dazao.xyz}
LOCAL_PORT=${LOCAL_PORT:-18200}

cd "$APP_DIR"

echo "== 1. 检查部署产物 =="
missing=0
for f in compose.yaml Dockerfile app.jar site.conf medkg.locations.conf backend.env; do
    if [ ! -f "$f" ]; then
        echo "缺少文件: $APP_DIR/$f"
        missing=1
    fi
done
for d in runtime web admin collectors; do
    if [ ! -d "$d" ]; then
        echo "缺少目录: $APP_DIR/$d"
        missing=1
    fi
done
if [ "$missing" -ne 0 ]; then
    echo "产物不完整，终止部署"
    exit 1
fi

# 用户端目录只读挂载到 /srv/medkg，Docker 需要预先存在的后台子挂载点。
mkdir -p "$APP_DIR/web/admin"

echo "== 2. 校验 compose 配置 =="
docker compose config -q

echo "== 3. 构建后端镜像 =="
if docker image inspect medkg-backend >/dev/null 2>&1; then
    echo "镜像 medkg-backend 已存在，跳过构建"
else
    docker build -t medkg-backend .
fi

echo "== 4. 启动服务 =="
docker compose up -d
docker compose ps

echo "== 5. 等待后端就绪 =="
ready=0
for _ in $(seq 1 60); do
    code=$(curl -s -o /dev/null -w '%{http_code}' "http://127.0.0.1:${LOCAL_PORT}/medkg/api/captchaImage" || true)
    if [ "$code" = "200" ]; then
        ready=1
        echo "后端已就绪"
        break
    fi
    sleep 3
done
if [ "$ready" -ne 1 ]; then
    echo "后端未就绪，最近日志如下"
    docker compose logs --tail=80 backend
    exit 1
fi

echo "== 6. 接入宿主 Nginx =="
SNIPPET_DIR=/etc/nginx/snippets
SNIPPET=$SNIPPET_DIR/medkg.locations.conf
mkdir -p "$SNIPPET_DIR"
# conf.d 会被 nginx 在 http 上下文自动加载，只含 location 的片段必须放到 snippets 再 include
if [ -f /etc/nginx/conf.d/medkg.locations.conf ]; then
    rm -f /etc/nginx/conf.d/medkg.locations.conf
    echo "已移除误放在 conf.d 的 medkg 片段"
fi
install -m 0644 "$APP_DIR/medkg.locations.conf" "$SNIPPET"

candidates=$(grep -RlE "server_name[^;]*${SITE_HOST}" /etc/nginx/sites-enabled /etc/nginx/conf.d 2>/dev/null \
    | grep -vE '\.bak\.|medkg\.locations\.conf' || true)
conf=""
for f in $candidates; do
    case "$f" in
        /etc/nginx/sites-enabled/*)
            if grep -qE 'listen[[:space:]]+([^;]*:)?80([^0-9]|$)' "$f"; then
                conf="$f"
                break
            fi
            ;;
    esac
done
if [ -z "$conf" ]; then
    for f in $candidates; do
        if grep -qE 'listen[[:space:]]+([^;]*:)?80([^0-9]|$)' "$f"; then
            conf="$f"
            break
        fi
    done
fi
if [ -z "$conf" ]; then
    conf=$(printf '%s\n' "$candidates" | head -1)
fi
if [ -z "$conf" ]; then
    echo "未找到 ${SITE_HOST} 的 server 配置，请手动加入 include $SNIPPET"
    exit 1
fi
echo "候选 Nginx 配置:" "$candidates"
echo "目标 Nginx 配置: $conf"
if grep -q 'medkg.locations.conf' "$conf"; then
    sed -i 's#/etc/nginx/conf.d/medkg.locations.conf#/etc/nginx/snippets/medkg.locations.conf#' "$conf"
    echo "Nginx 已包含 medkg 配置"
else
    backup="${conf}.bak.$(date +%s)"
    cp "$conf" "$backup"
    awk -v inc="    include ${SNIPPET};" '
        { print }
        !done && /server_name[^;]*dazao\.xyz/ { print inc; done = 1 }
    ' "$backup" > "$conf"
    if ! nginx -t; then
        cp "$backup" "$conf"
        echo "Nginx 配置校验失败，已回滚到 $backup"
        exit 1
    fi
    echo "已写入 include，备份为 $backup"
fi
nginx -t
nginx -s reload

echo "== 7. 验证访问 =="
for path in /medkg/ /medkg/admin/ /medkg/api/captchaImage; do
    printf '%-28s' "$path"
    curl -s -o /dev/null -w '%{http_code}\n' -H "Host: ${SITE_HOST}" "http://127.0.0.1${path}"
done

echo "部署完成：http://${SITE_HOST}/medkg/ 与 http://${SITE_HOST}/medkg/admin/"

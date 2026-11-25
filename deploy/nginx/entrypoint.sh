#!/bin/sh
# 按 SITE_DOMAINS 和证书是否已经申请到，生成 nginx 配置后启动；之后每分钟看一次证书文件，
# 证书第一次申请到或续期后自动重新生成配置并 reload，不用手动重启。
# - 有证书：只认 SITE_DOMAINS 里的域名，http 跳 https；用 IP 或别的域名访问直接断开（备案要求不能用 IP 打开网站）
# - 还没证书（第一次申请前）：IP 和域名都先走 http，免得申请证书时把自己挡在外面
set -e

FIRST=$(echo "$SITE_DOMAINS" | awk '{print $1}')
CERT_DIR="/etc/letsencrypt/live/$FIRST"
CONF=/etc/nginx/conf.d/default.conf

render() {
    {
        if [ -n "$FIRST" ] && [ -f "$CERT_DIR/fullchain.pem" ]; then
            echo "server {"
            echo "    listen 80 default_server;"
            echo "    listen 443 ssl default_server;"
            echo "    server_name _;"
            echo "    ssl_reject_handshake on;"
            echo "    return 444;"
            echo "}"
            echo "server {"
            echo "    listen 80;"
            echo "    server_name $SITE_DOMAINS;"
            echo "    location /.well-known/acme-challenge/ { root /var/www/certbot; }"
            echo "    location / { return 301 https://\$host\$request_uri; }"
            echo "}"
            echo "server {"
            echo "    listen 443 ssl;"
            echo "    http2 on;"
            echo "    server_name $SITE_DOMAINS;"
            echo "    ssl_certificate $CERT_DIR/fullchain.pem;"
            echo "    ssl_certificate_key $CERT_DIR/privkey.pem;"
            echo "    ssl_protocols TLSv1.2 TLSv1.3;"
            echo "    ssl_session_cache shared:SSL:10m;"
            echo "    include /etc/nginx/snippets/app.conf;"
            echo "}"
        else
            echo "server {"
            echo "    listen 80 default_server;"
            echo "    server_name _;"
            echo "    location /.well-known/acme-challenge/ { root /var/www/certbot; }"
            echo "    include /etc/nginx/snippets/app.conf;"
            echo "}"
        fi
    } > "$CONF"
}

stamp() {
    stat -c %Y "$CERT_DIR/fullchain.pem" 2>/dev/null || echo none
}

render
if [ -n "$FIRST" ]; then
    (
        last=$(stamp)
        while sleep 60; do
            now=$(stamp)
            if [ "$now" != "$last" ]; then
                last=$now
                render && nginx -s reload && echo "证书有更新，nginx 已重新加载"
            fi
        done
    ) &
fi
exec nginx -g "daemon off;"

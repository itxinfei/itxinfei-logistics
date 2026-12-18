FROM nginx:1.30.8-alpine

LABEL org.opencontainers.image.title="itxinfei-logistics-admin-ui-vue3" \
      org.opencontainers.image.description="心飞物流TMS 后台管理端（Vue3 + Element Plus）静态站点"

# nginx 官方镜像的 docker-entrypoint 会把 templates 目录下的 *.template
# 用环境变量渲染后输出到 /etc/nginx/conf.d/，所以这里放模板而不是成品 conf
COPY nginx.conf /etc/nginx/templates/default.conf.template

# 构建产物（本机 `vite build` 已产出，构建镜像时只做 COPY，毫秒级）
COPY dist/ /usr/share/nginx/html/

# 两个变量由 nginx 模板渲染，启动时可用 -e 覆盖
#   NGINX_HOST                     server_name
#   DOCKER_REQUEST_DOMAIN_PREFIX   网关地址（容器名，需与网关同网络）
ENV NGINX_HOST=127.0.0.1 \
    DOCKER_REQUEST_DOMAIN_PREFIX=http://itxinfei-logistics-gateway:8760

EXPOSE 80

HEALTHCHECK --interval=30s --timeout=5s --start-period=10s --retries=5 \
  CMD wget -q -O /dev/null http://127.0.0.1/ || exit 1

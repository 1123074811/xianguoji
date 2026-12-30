FROM nginx:1.27-alpine
ARG FRONTEND
COPY docker/nginx.conf /etc/nginx/conf.d/default.conf
COPY ${FRONTEND}/dist/docker/ /usr/share/nginx/html/
COPY docker/seed/product/ /usr/share/nginx/html/seed/product/

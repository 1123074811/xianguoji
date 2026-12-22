FROM nginx:1.27-alpine
ARG FRONTEND
COPY docker/nginx.conf /etc/nginx/conf.d/default.conf
COPY ${FRONTEND}/dist/docker/ /usr/share/nginx/html/

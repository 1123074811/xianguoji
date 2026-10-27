# S-16: 多阶段构建，非 root 运行
FROM eclipse-temurin:17-jre-alpine AS runtime

RUN apk add --no-cache wget && addgroup -S app && adduser -S app -G app

WORKDIR /app

COPY target/xianguoji-server-1.0.0.jar app.jar

RUN mkdir -p /var/log/xianguoji /data/xianguoji/upload     && chown app:app app.jar /var/log/xianguoji /data/xianguoji/upload

USER app

EXPOSE 8080

ENTRYPOINT ["java", \
    "-XX:+UseG1GC", \
    "-XX:MaxRAMPercentage=75.0", \
    "-Djava.security.egd=file:/dev/./urandom", \
    "-jar", "app.jar"]

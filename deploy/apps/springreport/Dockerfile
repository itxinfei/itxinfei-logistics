# SpringReport 报表后端镜像（开源版 2.3.6，Spring Boot 2.7.12 / JDK8 源码，用 JDK17 运行）
#
# 为什么单独建镜像而不是并入主仓：
#   主仓是 Spring Boot 4.0.10 + JDK25，SpringReport 开源版是 Boot 2.7.12 + javax.*，
#   两者不能放在同一个 JVM 里；它只能作为独立服务旁路部署，主仓通过 iframe + 票据对接。
#
# 构建（jar 由 88 上 Maven 离线构建产出，304MB fat jar）：
#   docker build -f deploy/apps/springreport/Dockerfile -t xinfei/report-api:2.3.6 deploy/apps/springreport
# 需要把 SpringReport.jar 放在本目录（构建上下文）中。
FROM docker.1panel.live/library/eclipse-temurin:17-jre

LABEL org.opencontainers.image.title="xinfei-report-api" \
      org.opencontainers.image.description="SpringReport 报表引擎（独立旁路部署）" \
      org.opencontainers.image.version="2.3.6"

ENV TZ=Asia/Shanghai \
    LANG=C.UTF-8 \
    JAVA_OPTS="-Xms512m -Xmx1536m -XX:+UseG1GC -XX:MaxGCPauseMillis=200 -XX:MaxMetaspaceSize=256m -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/app/logs"

WORKDIR /app
COPY SpringReport.jar /app/SpringReport.jar

# 9099 业务端口；9016 actuator（仅内网）
EXPOSE 9099 9016

# 配置全部走挂载的 /app/conf/application.properties，不打进镜像，避免密码进 git
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -Dfile.encoding=UTF-8 -jar /app/SpringReport.jar --spring.config.additional-location=file:/app/conf/"]

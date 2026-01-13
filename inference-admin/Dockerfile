# 贝尔实验室 Spring 官方推荐镜像 JDK下载地址 https://bell-sw.com/pages/downloads/
FROM bellsoft/liberica-openjdk-rocky:17.0.15-cds
#FROM bellsoft/liberica-openjdk-rocky:21.0.7-cds
#FROM findepi/graalvm:java17-native

LABEL maintainer="hetu@automaticox.com"

RUN mkdir -p /home/hetu/inference/service/hetu-inference/logs \
    /home/hetu/inference/service/hetu-inference/image-temp-dir \
    /home/hetu/inference/service/hetu-inference/stream-temp-dir \
    /home/hetu/inference/service/hetu-inference/skywalking/agent

WORKDIR /home/hetu/inference/service/hetu-inference

ENV SPRING_PROFILES_ACTIVE=prod SERVER_PORT=8880 SNAIL_PORT=28080 LANG=C.UTF-8 LC_ALL=C.UTF-8 JAVA_OPTS="-Djava.awt.headless=true -Dawt.useSystemAAFontSettings=on -Dswing.aatext=true"

EXPOSE ${SERVER_PORT}
# 暴露 snail job 客户端端口 用于定时任务调度中心通信
#EXPOSE ${SNAIL_PORT}

ADD ./target/hetu-inference.jar.jar ./inference.jar

SHELL ["/bin/bash", "-c"]

ENTRYPOINT java -Djava.security.egd=file:/dev/./urandom -Dserver.port=${SERVER_PORT} \
#           -Dsnail-job.port=${SNAIL_PORT} \
           # 应用名称 如果想区分集群节点监控 改成不同的名称即可
           #-Dskywalking.agent.service_name=inference-server \
           #-javaagent:/inference/skywalking/agent/skywalking-agent.jar \
           -XX:+HeapDumpOnOutOfMemoryError -XX:+UseZGC ${JAVA_OPTS} \
           -jar inference.jar \
           --spring.profiles.active=${SPRING_PROFILES_ACTIVE}


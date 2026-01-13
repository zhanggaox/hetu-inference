# 使用 CUDA 11.8 runtime 镜像（更轻量，仅运行时库）
# ONNX Runtime 1.17.3 编译时基于 CUDA 11.8 + cuDNN 8.6
# 与 NVIDIA 驱动 535.x 兼容
FROM nvidia/cuda:11.8.0-runtime-ubuntu22.04
LABEL maintainer="hetu@automaticox.com"

# 设置时区
RUN ln -sf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime \
    && echo "Asia/Shanghai" > /etc/timezone

# 更新并安装基础依赖
RUN apt-get update && apt-get install -y \
    docker.io \
    && rm -rf /var/lib/apt/lists/*

# 安装 OpenJDK 17 和 JavaCV/OpenCV 所需的系统库
RUN apt-get update && apt-get install -y \
    openjdk-17-jdk \
    libgomp1 \
    libglib2.0-0 \
    libsm6 \
    libxext6 \
    libxrender1 \
    libgl1-mesa-glx \
    && rm -rf /var/lib/apt/lists/*

# 安装cuDNN运行时库（runtime镜像不包含，ORT CUDA EP需要）
RUN apt-get update && apt-get install -y \
    libcudnn8=8.6.0.163-1+cuda11.8 \
    && rm -rf /var/lib/apt/lists/*

RUN mkdir -p /home/hetu/inference/service/hetu-inference/logs \
           /home/hetu/inference/service/hetu-inference/image-temp-dir \
           /home/hetu/inference/service/hetu-inference/stream-temp-dir \
           /home/hetu/inference/service/hetu-inference/skywalking/agent

# 设置 JAVA_HOME
ENV JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64
ENV PATH=$JAVA_HOME/bin:$PATH

# 设置 NVIDIA 相关环境变量（启用 GPU 支持）
ENV NVIDIA_DRIVER_CAPABILITIES=compute,utility
ENV NVIDIA_VISIBLE_DEVICES=all

# 设置 CUDA 和 cuDNN 库路径（ONNX Runtime 需要）
# CUDA 11.8 库位置
ENV LD_LIBRARY_PATH=/usr/local/cuda/lib64:/usr/local/cuda/lib64/stubs:/usr/lib/x86_64-linux-gnu:$LD_LIBRARY_PATH

# 设置CUDA工具链路径
ENV CUDA_HOME=/usr/local/cuda
ENV PATH=$CUDA_HOME/bin:$PATH

# 设置默认 Spring 配置环境
ENV SPRING_CONFIG_LOCATION=file:/config/
ENV SPRING_CONFIG_IMPORT=optional:file:/config/
ENV SPRING_PROFILES_ACTIVE=prod
ENV LANG=C.UTF-8
ENV LC_ALL=C.UTF-8
ENV JAVA_OPTS="-Djava.awt.headless=true -Dawt.useSystemAAFontSettings=on -Dswing.aatext=true -Xms4g -Xmx8g -Xmn2g -XX:MetaspaceSize=256m -XX:MaxMetaspaceSize=512m -XX:MaxDirectMemorySize=2g -XX:+UseG1GC -XX:MaxGCPauseMillis=200 -XX:G1HeapRegionSize=8m -XX:InitiatingHeapOccupancyPercent=45 -XX:+HeapDumpOnOutOfMemoryError -XX:HeapDumpPath=/home/hetu/inference/service/hetu-inference/logs/heapdump-v5.hprof"

VOLUME /tmp
WORKDIR /home

# 添加应用 JAR 包
ADD hetu-inference.jar inference.jar

# 暴露端口
EXPOSE 8880

# 启动应用
ENTRYPOINT ["sh", "-c", "java -server -Dfile.encoding=UTF-8 -Djava.awt.headless=true $JAVA_OPTS -jar inference.jar --spring.profiles.active=${SPRING_PROFILES_ACTIVE}"]

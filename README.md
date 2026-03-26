# 一、核心概念体系

## 1. 标签 (Label) 体系

### 1.1 标签基础概念

标签是模型输出的基本语义单元，每个模型都有固定的标签集合，但在不同版本中保持一致。

**标签特征**:

- **固定性**: 同一模型的所有版本使用相同的标签集合
- **语义一致性**: 标签含义在版本间保持不变
- **索引映射**: 每个标签对应模型输出中的固定索引位置

### 1.2 标签与模型的关系

```mermaid
graph TD 
A[模型Model] --> B[标签集合] 
A --> C[版本v1.0] 
A --> D[版本v1.1] 
A --> E[版本v1.2]
B --> B1[标签1: person]
B --> B2[标签2: car]
B --> B3[标签3: ship]

C --> B
D --> B
E --> B
```

## 2. 服务 (Server) 体系

### 2.1 服务与标签的一对一关系

每个服务节点专门服务于特定的标签，实现专业化分工。

**服务特征**:

- **标签专属性**: 每个服务只处理特定的标签类别
- **资源配置优化**: 根据标签复杂度配置相应计算资源
- **负载隔离**: 不同标签的处理互不影响

### 2.2 服务标签映射

```mermaid
graph TD 
A[服务节点] --> B[专属标签]
A1[服务-001] --> B1[人员检测标签]

A2[服务-002] --> B3[车辆检测标签]

A3[服务-003] --> B5[船只检测标签]
```

## 3. 能力 (Ability) 体系

### 3.1 能力构成原理

能力是由多个专业化服务组合而成的功能单元，实现复杂业务需求。

**能力特征**:

- **服务组合性**: 一个能力整合多个服务节点
- **功能完整性**: 提供端到端的业务解决方案
- **协同工作**: 多服务间协调配合完成复杂任务

### 3.2 能力服务架构

```mermaid
graph TD 
A[业务能力] --> B[服务组合]
A1[海上综合监测能力] --> B1[船只检测服务]
A1 --> B2[人员搜救服务]
A1 --> B3[环境异常服务]

A2[城市安防能力] --> B4[人脸识别服务]
A2 --> B5[车辆追踪服务]
A2 --> B6[行为分析服务]

A3[工业质检能力] --> B7[缺陷检测服务]
A3 --> B8[尺寸测量服务]
A3 --> B9[质量评估服务]
```

## 4. 场景 (Scene) 体系

### 4.1 场景构成原理

场景是面向具体业务需求的能力组合，通过不同能力的协调配合解决复杂问题。

**场景特征**:

- **能力集成性**: 整合多个不同类型的业务能力
- **业务导向性**: 针对特定行业或应用场景定制
- **动态适应性**: 可根据需求灵活调整能力组合

### 4.2 场景能力架构

```mermaid
graph TD 
A[业务场景] --> B[能力组合]
A1[海事监管场景] --> B1[海上监测能力]
A1 --> B2[违规识别能力]
A1 --> B3[应急响应能力]

A2[智慧港口场景] --> B4[货物识别能力]
A2 --> B5[安全防护能力]
A2 --> B6[效率优化能力]

A3[海洋环保场景] --> B7[污染监测能力]
A3 --> B8[生态评估能力]
A3 --> B9[预警响应能力]
```

## 5. 完整体系架构图

```mermaid
graph TD 
%% 标签层（模型固有） 
L1[标签集合1] --> M1[模型A] 
L2[标签集合2] --> M2[模型B] 
L3[标签集合3] --> M3[模型C]
%% 服务层（标签一对一）
M1 --> S1[服务X1]
M1 --> SM12[服务X2]
M1 --> SM13[服务X3]
M2 --> S2[服务Y1]
M2 --> SM22[服务Y2]
M2 --> SM23[服务Y3]
M3 --> S3[服务Z1]
M3 --> SM32[服务Z2]
M3 --> SM33[服务Z3]

%% 能力层（服务组合）
SM12 --> AB1[能力Alpha]
SM22 --> AB1
SM12 --> AB2[能力Beta]
SM32 --> AB2

%% 场景层（能力组合）
AB1 --> SC1[场景Scenario1]
AB2 --> SC1
AB1 --> SC2[场景Scenario2]
AB2 --> SC2

%% 应用层
SC1 --> APP1[海事监管应用]
SC2 --> APP2[港口管理应用]
```

## 6. 数据流转示例

### 6.1 完整处理链路

输入数据流: 摄像头视频 → 场景选择 → 能力分发 → 服务处理 → 模型推理 → 标签输出
具体示例:

1. 海面监控摄像头输入视频流
2. 匹配到"海事监管场景"
3. 场景激活"海上综合监测能力"
4. 能力调度"船只检测服务"和"人员搜救服务"
5. 服务调用对应模型进行推理
6. 模型输出固定标签集合的结果
7. 各服务结果汇总形成完整分析报告

### 6.2 配置依赖关系

```java
// 完整的层次化配置结构 
Scene(场景: 海事监管) 
├── Abilities(能力组合) 
│ ├── MaritimeMonitoringAbility(海上监测能力) 
│ │ ├── Services(服务组合) 
│ │ │ ├── ShipDetectionService(船只检测服务)
│ │ │ │ ├── Model(yolov11-ship) 
│ │ │ │ └── Labels([ship, fishing_boat, cargo_ship]) 
│ │ │ └── PersonRescueService(人员搜救服务) 
│ │ │ ├── Model(yolov8-person) 
│ │ │ └── Labels([person, group_of_people]) 
│ │ └── Coordination(协调逻辑) 
│ └── ViolationRecognitionAbility(违规识别能力) 
│ └── Services(...) 
└── Orchestration(场景编排) 
├── TriggerConditions(触发条件) 
└── ResultIntegration(结果整合)
```

这样的体系结构确保了：

1. **标签一致性**: 同一模型各版本标签保持一致
2. **服务专业化**: 每个服务专注处理特定标签
3. **能力灵活性**: 通过服务组合实现复杂功能
4. **场景适应性**: 根据业务需求灵活配置能力组合

这种分层架构既保证了系统的专业性和稳定性，又提供了足够的灵活性来应对多样化的业务需求。

# 二、视频任务流程图

```mermaid
graph TD
    A[开始视频处理] --> B[创建GPU视频任务GpuVideoTask]
    B --> C[启动视频处理管道startVideoPipeline]
    
    C --> D[启动解码线程<br/>startFrameDecoder<br/>- 从视频流解码帧<br/>- 存储到RingBuffer<br/>- 按采样间隔投递AI队列]
    C --> E[启动AI分析线程<br/>startFrameAnalyzer<br/>- 从AI队列获取帧<br/>- 执行推理<br/>- 结果存储到MetaCache]
    C --> F[启动推流线程<br/>startStreamPusher<br/>- 从RingBuffer获取帧<br/>- 从MetaCache查询检测结果<br/>- 画框并推流]
    
    D --> D1[创建FFmpegFrameGrabber<br/>支持硬件加速解码]
    D1 --> D2[持续grab图像帧<br/>按目标FPS控制]
    D2 --> D3[将Mat存储到RingBuffer<br/>并按采样间隔放入AI队列]
    
    E --> E1[等待组件初始化<br/>使用CountDownLatch同步]
    E1 --> E2[从AI队列poll帧数据]
    E2 --> E3[执行推理processFrame<br/>调用FrameAggregator]
    E3 --> E4[FrameAggregator处理<br/>- 支持多场景并行处理<br/>- 调用ONNX推理引擎<br/>- 过滤和合并结果]
    E4 --> E5[将DetectionMeta<br/>存入Caffeine缓存]
    
    E5 --> E6{是否有检测结果?}
    E6 -->|是| E7[提交异步任务submitAsyncTasks<br/>- 生成告警消息<br/>- 写入Redis队列]
    E6 -->|否| E8[继续处理下一帧]
    E7 --> E9[创建AiVideoNotificationMessage<br/>序列化后放入Redis队列<br/>ai:video:notification:queue]
    
    F --> F1[计算目标帧ID<br/>latestId - delayFrames]
    F1 --> F2[从RingBuffer获取帧]
    F2 --> F3{是否有帧数据?}
    F3 -->|是| F4[从MetaCache查询meta<br/>或使用hold策略]
    F3 -->|否| F5[复用上一帧输出]
    F4 --> F6[clone Mat并画框<br/>使用drawBoxes方法]
    F6 --> F7[编码推流<br/>使用FFmpegFrameRecorder]
    F5 --> F7
    F7 --> F8[继续下一帧]
    F8 --> F1
    
    E7 --> G[AiVideoNotificationConsumer<br/>消费Redis队列消息]
    G --> G1[反序列化消息<br/>AiVideoNotificationMessage]
    G1 --> G2[处理业务逻辑handleMessage<br/>- 合并结果<br/>- 上传图片到MinIO<br/>- 记录日志<br/>- 发送通知]
    G2 --> G3[上传原始图片<br/>到MinIO]
    G3 --> G4[上传溯源图片<br/>到MinIO]
    G4 --> G5[上传处理后图片<br/>到MinIO]
    G5 --> G6[记录视频任务日志<br/>VideoTaskLog]
    G6 --> G7[异步通知下游服务<br/>notifyDownstream]
    
    D2 --> H{任务是否运行中?}
    H -->|是| D3
    H -->|否| I[停止任务]
    E2 --> J{任务是否运行中?}
    J -->|是| E3
    J -->|否| I
    F8 --> K{任务是否运行中?}
    K -->|是| F1
    K -->|否| I
    
    I --> L[清理资源cleanup<br/>- 停止所有线程<br/>- 关闭队列<br/>- 释放Mat内存<br/>- 清理缓存]
    L --> M[结束]
    
    style A fill:#e1f5fe
    style M fill:#e8f5e8
    style D fill:#fff3e0
    style E fill:#fff3e0
    style F fill:#fff3e0
    style G fill:#f3e5f5
    style I fill:#ffebee

```

# 三、核心推理设计

## 1. 模块概述

**inference-ai** 是河图智能推理平台的核心AI处理模块，负责视频流分析、图像处理、模型推理等核心功能。该模块基于ONNX Runtime和gRPC技术栈，支持多种AI模型的部署和推理。

### 1.1 模块定位

- **功能定位**: AI中台核心处理模块
- **技术栈**: ONNX Runtime + gRPC + JavaCV（OpenCV + FFmpeg）
- **部署方式**: Spring Boot服务
- **主要职责**: 视频分析、图像处理、模型推理、插件扩展

## 2. 整体架构设计

### 2.1 核心组件架构图

```mermaid
graph TD 
A[API Controller层] --> B[Service业务层] 
B --> C[Runtime运行时层] 
B --> D[ONNX推理引擎] 
B --> E[Plugin插件管理]
C --> F[视频管道编排器]
C --> G[帧聚合器]
C --> H[推理任务管理]

D --> I[模型加载]
D --> J[预处理]
D --> K[推理执行]
D --> L[后处理]

E --> M[插件加载]
E --> N[动态路由]
E --> O[生命周期管理]

F --> P[解码器]
F --> Q[分析器]
F --> R[推流器]

G --> S[帧缓存]
G --> T[批处理]
G --> U[场景聚合]
```

### 2.2 技术栈依赖关系

```mermaid
graph LR 
A[Spring Boot] --> B[ONNX Runtime] 
A --> C[gRPC] 
A --> D[OpenCV] 
A --> E[FFmpeg] 
A --> F[Redis] 
A --> G[MinIO]
B --> H[CUDA/Ascend]
C --> I[Protocol Buffers]
D --> J[图像绘制]
E --> K[视频编解码、硬件加速]
```

## 3. 功能模块详解

### 3.1 核心服务层 (Service Layer)

#### 3.1.1 算法服务 (AlgorithmService)

**主要职责**:

- 视频流处理任务管理
- 图像分析任务调度
- 推理结果合并与优化
- 自动化任务监控与回收

**核心方法**:

- `processVideo()`: 视频流分析处理
- `processImage()`: 图像分析处理  
- `stopProcessVideo()`: 任务停止与资源清理
- `doProcessImageForPlugin()`: 插件图像处理

#### 3.1.2 插件管理服务 (PluginManager)

**主要职责**:

- 动态插件加载与卸载
- 插件生命周期管理
- 数据库迁移脚本执行
- Controller自动注册

### 3.2 运行时层 (Runtime Layer)

#### 3.2.1 视频管道编排器 (VideoPipelineOrchestrator)

**架构特点**:

- **统一时间线**: 保证解码、分析、推流的时间同步
- **延迟对齐**: 通过环形缓冲区实现帧同步
- **多任务隔离**: 每个任务独立上下文，避免帧混流
- **资源限频**: 告警通知和日志输出频率控制

#### 3.2.2 帧聚合器 (FrameAggregator)

**核心功能**:

- 帧批处理优化
- 多场景结果聚合
- 异步处理调度
- 超时控制机制

#### 3.2.3 推理任务管理 (VideoInferenceTask)

**多线程池架构**:

- 定时任务执行器
- 主任务执行器
- 批量分析执行器
- 帧分析执行器

### 3.3 ONNX推理引擎

#### 3.3.1 推理引擎核心 (OnnxInferenceEngine)

**核心特性**:

- **多实例架构**: 支持单模型多实例并行推理
- **设备自适应**: 自动检测CUDA/Ascend/CPU设备
- **负载均衡**: 轮询分配模型实例
- **预热机制**: 模型加载后的预热推理

#### 3.3.2 预处理模块 (OnnxPreprocessor)

**处理流程**:

- letterbox缩放
- BGR->RGB转换
- 归一化处理
- NCHW格式转换

#### 3.3.3 后处理模块 (PostprocessDispatcher)

**支持的后处理器**:

- `YoloSegPostprocessor`: YOLO分割后处理
- `YoloV5Postprocessor`: YOLOv5检测后处理
- `YoloV8V11Postprocessor`: YOLOv8/v11后处理
- `DetrPostprocessorStub`: DETR预留
- `VitPostprocessorStub`: ViT预留

## 4. 视频分析业务线

### 4.1 视频处理流程

```mermaid
graph LR 
A[视频源] --> B[FFmpeg解码] 
B --> C[帧采样] 
C --> D[AI分析队列] 
D --> E[ONNX推理] 
E --> F[结果后处理] 
F --> G[跟踪补帧] 
G --> H[推流编码] 
H --> I[RTMP推流]
E --> J[告警判断]
J --> K[Redis通知]
```

### 4.2 核心处理阶段

#### 阶段1: 视频解码与抽帧

- 解码帧率: 20fps
- 采样间隔: 每10帧分析一次
- 实际分析帧率: 约2fps

#### 阶段2: 帧聚合与批处理

- 多场景并行处理
- 异步结果聚合
- 超时控制机制

#### 阶段3: 推理与后处理

- ONNX模型推理
- 结果后处理分发
- 性能监控诊断

#### 阶段4: 跟踪与可视化

- ByteTrack/SORT跟踪算法
- OpenCV可视化绘制
- 多边形和掩码处理

### 4.3 告警机制

#### 告警去重策略

- trackId级别去重 (30分钟有效期)
- 时间窗口限频 (最小2秒间隔)

#### 告警通知流程

- Redis消息队列通知
- JSON格式消息序列化
- 实时告警推送

## 5. ONNX相关逻辑详解

### 5.1 模型加载与管理

#### 多实例架构设计

```java
// 每个模型版本支持多个并行实例 
private final Map<String, List<OnnxModelSession>> modelSessions = new ConcurrentHashMap<>();
// 实例轮询分配 
public OnnxModelSession getNextSession(String modelVersion) { 
    List<OnnxModelSession> sessions = modelSessions.get(modelVersion); 
    AtomicLong counter = sessionRoundRobin.computeIfAbsent(modelVersion, k -> new AtomicLong(0)); 
    long index = counter.getAndIncrement() % sessions.size(); 
    return sessions.get((int) index); 
}
```

#### 设备自适应配置

- 优先级: Ascend > CUDA > CPU
- 自动设备检测和验证
- 多卡并行支持

### 5.2 推理执行流程

#### 完整推理链路

1. 预处理 (Ultralytics YOLO格式)
2. 张量构建和输入准备
3. 模型推理执行
4. 结果后处理分发
5. 性能监控和诊断

#### 性能优化措施

- 模型预热机制
- 批处理优化
- 内存池化管理
- 异步处理调度

### 5.3 后处理核心算法

#### YOLO分割后处理

- det和proto输出解析
- NMS过滤算法
- 掩码生成和多边形提取
- 跨类别处理支持

#### NMS算法实现

- 置信度排序
- IOU计算与抑制
- 跨类别NMS支持
- 动态阈值调整

## 6. 插件扩展机制

### 6.1 插件架构设计

```mermaid
graph TB 
A[PluginManager] --> B[Jar文件扫描] 
B --> C[类加载器隔离] 
C --> D[Spring上下文] 
D --> E[组件注册] 
E --> F[Controller映射] 
E --> G[Service注入]
```

### 6.2 插件生命周期

1. **插件加载**: Jar文件扫描和类加载器创建
2. **组件扫描**: Spring组件和Mapper配置识别
3. **上下文初始化**: 独立Spring应用上下文创建
4. **插件注册**: AiPlugin接口实现类注册
5. **资源清理**: 插件卸载时的资源回收

## 7. 性能优化策略

### 7.1 资源管理优化

#### 线程池配置

- 视频任务线程池 (8线程)
- 批量分析线程池 (可配置)
- 帧分析线程池 (批量分析线程数×2)

#### 内存管理

- Mat对象池化复用
- 缓存淘汰策略 (LRU + TTL)
- 垃圾回收优化

### 7.2 推理性能优化

#### 模型预热

- 虚拟图像推理预热
- GPU显存预加载
- 多实例并发预热

#### 批处理优化

- 动态批处理大小调整
- 超时控制机制
- 队列压力控制

## 8. 监控与运维

### 8.1 健康检查机制

#### 任务状态监控

- 线程池活跃度检查
- 队列状态监控
- 资源使用率统计

#### 自动故障恢复

- 源流失效自动检测
- 长期无帧自动停止
- 任务异常自动重启

### 8.2 日志与追踪

#### 结构化日志

- 性能诊断日志
- 任务状态变更日志
- 错误堆栈追踪

## 9. 部署配置

### 9.1 环境变量配置

```yaml
# 忽略不展示，查看dev.yml即可
```

### 9.2 依赖版本

- protobuf: 3.25.3
- grpc: 1.63.0
- javacv: 1.5.9
- onnxruntime: 1.17.3

## 10. 总结

**inference-ai** 模块采用了现代化的微服务架构设计，具有以下核心优势：

1. **高性能**: 基于ONNX Runtime的多实例并行推理架构
2. **高可用**: 完善的任务监控和自动故障恢复机制  
3. **可扩展**: 插件化架构支持业务快速迭代
4. **易运维**: 结构化日志和健康检查便于监控
5. **标准化**: 统一的API接口和数据格式

该模块为河图智能平台提供了稳定可靠的AI推理能力，支撑着视频监控、智能分析等核心业务场景。

## 11.视频处理流程图

```mermaid
graph TD
    A[视频源输入] --> B[FFmpeg解码器]
    B --> C[帧采样器<br/>20fps→2fps]
    C --> D[AI分析队列]
    D --> E[ONNX推理引擎]
    
    E --> F[Yolo分割后处理]
    E --> G[Yolo检测后处理]
    E --> H[Yolov8/v11后处理]
    
    F --> I[NMS过滤]
    G --> I
    H --> I
    
    I --> J[ByteTrack跟踪]
    J --> K[可视化绘制]
    K --> L[RTMP推流]
    
    I --> M[告警判断]
    M --> N[Redis通知队列]
    N --> O[下游消费]
    
    P[模型管理] --> Q[多实例加载]
    Q --> R[轮询分配]
    R --> E
    
    S[插件系统] --> T[动态加载]
    T --> U[业务扩展]
    U --> E
    
    V[配置中心] --> W[参数调优]
    W --> X[性能监控]
    X --> Y[自动调节]
```

## 12.时序图

```mermaid
sequenceDiagram
    participant Client as 客户端
    participant API as API控制器
    participant Service as 算法服务
    participant Pipeline as 视频管道
    participant ONNX as ONNX引擎
    participant Redis as Redis缓存
    participant Stream as RTMP推流

    Client->>API: 启动视频分析请求
    API->>Service: processVideo(taskId, cameraId, url)
    Service->>Pipeline: startFrameDecoder(task, url)
    Service->>Pipeline: startFrameAnalyzer(task)
    
    loop 视频处理循环
        Pipeline->>ONNX: 提交帧进行推理
        ONNX->>ONNX: 预处理(letterbox+NCHW)
        ONNX->>ONNX: 模型推理执行
        ONNX->>ONNX: 后处理(NMS+跟踪)
        ONNX-->>Pipeline: 返回分析结果
        
        Pipeline->>Pipeline: 跟踪补帧处理
        Pipeline->>Pipeline: 可视化绘制
        Pipeline->>Stream: 推流编码发送
        
        alt 检测到目标
            Pipeline->>Redis: 发送告警消息
            Redis-->>Client: 实时告警通知
        end
    end
    
    Client->>API: 停止视频分析
    API->>Service: stopProcessVideo(taskId)
    Service->>Pipeline: cleanup(task)
    Service->>ONNX: unloadModel(modelVersion)

```


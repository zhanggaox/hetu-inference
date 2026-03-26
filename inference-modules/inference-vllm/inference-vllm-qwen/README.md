# vLLM SDK

vLLM OpenAI 兼容 SDK，支持 Qwen2-VL 等大模型的接口调用。

## 功能特性

- ✅ **完整接口支持** - 支持 7 个核心接口：tokenize、detokenize、chat/completions、completions、responses、score、rerank
- ✅ **流式输出** - 支持 SSE 流式响应，实时获取生成内容
- ✅ **异步调用** - 支持 CompletableFuture 异步调用
- ✅ **Builder 模式** - 流畅的 API 设计，易于使用
- ✅ **完善的异常处理** - 统一的异常体系
- ✅ **自动重试** - 可配置的重试策略
- ✅ **日志支持** - 集成 SLF4J 日志框架

## 快速开始

### 1. 添加依赖

```xml
<dependency>
    <groupId>org.dromara</groupId>
    <artifactId>inference-vllm</artifactId>
    <version>5.4.1</version>
</dependency>
```

### 2. 创建客户端

```java
// 方式1：快速创建
VllmClient client = VllmClient.create("http://localhost:8000");

// 方式2：使用 Builder
VllmClient client = VllmClient.builder()
    .baseUrl("http://localhost:8000")
    .apiKey("your-api-key")
    .enableLogging(true)
    .build();
```

### 3. 使用示例

#### Tokenize - 编码文本

```java
TokenizeCompletionRequest request = TokenizeCompletionRequest.builder()
    .model("Qwen2-VL-7B-Instruct")
    .prompt("你好世界")
    .returnTokenStrs(true)
    .build();

TokenizeResponse response = client.tokenize().tokenizeCompletion(request);
System.out.println("Token count: " + response.getCount());
```

#### Chat Completion - 对话生成

```java
ChatCompletionRequest request = ChatCompletionRequest.builder()
    .model("Qwen2-VL-7B-Instruct")
    .messages(Arrays.asList(
        Message.system("你是一个有帮助的AI助手"),
        Message.user("介绍一下北京")
    ))
    .temperature(0.7)
    .maxTokens(1000)
    .build();

ChatCompletionResponse response = client.completion().chatCompletion(request);
System.out.println("回复: " + response.getContent());
```

#### 流式输出

```java
ChatCompletionRequest request = ChatCompletionRequest.builder()
    .model("Qwen2-VL-7B-Instruct")
    .messages(List.of(Message.user("写一首诗")))
    .build();

client.completion().chatCompletionStreamContent(request, content -> {
    System.out.print(content); // 逐字输出
});
```

#### Rerank - 文档重排序

```java
RerankRequest request = RerankRequest.builder()
    .model("BAAI/bge-reranker-base")
    .query("法国的首都是什么?")
    .documents(Arrays.asList(
        "巴西的首都是巴西利亚",
        "法国的首都是巴黎",
        "马和牛都是动物"
    ))
    .topN(2)
    .build();

RerankResponse response = client.rerank().rerank(request);
response.getResults().forEach(result -> {
    System.out.println("文档: " + result.getDocument().getText());
    System.out.println("得分: " + result.getRelevanceScore());
});
```

## API 文档

### 主要类

- **VllmClient** - SDK 主入口
- **TokenizeApi** - Tokenize/Detokenize 接口
- **CompletionApi** - Chat/Completion 接口
- **RerankApi** - Score/Rerank 接口

### 配置选项

| 参数 | 类型 | 默认值 | 说明 |
|------|------|--------|------|
| baseUrl | String | - | vLLM 服务地址（必填） |
| apiKey | String | null | API 密钥（可选） |
| connectTimeout | Duration | 30秒 | 连接超时时间 |
| readTimeout | Duration | 5分钟 | 读取超时时间 |
| writeTimeout | Duration | 30秒 | 写入超时时间 |
| maxRetries | int | 3 | 最大重试次数 |
| enableLogging | boolean | false | 是否启用日志 |

## 完整示例

参考 [VllmClientExample.java](src/main/java/org/dromara/vllm/example/VllmClientExample.java)

## 技术栈

- OkHttp 4.12.0 - HTTP 客户端
- Jackson - JSON 序列化
- SLF4J - 日志接口
- Lombok - 代码简化

## 异常处理

SDK 定义了以下异常类型：

- **VllmException** - 基础异常
- **VllmApiException** - API 调用异常（包含状态码和响应体）
- **VllmAuthenticationException** - 认证异常

```java
try {
    ChatCompletionResponse response = client.completion().chatCompletion(request);
} catch (VllmAuthenticationException e) {
    // 认证失败
    log.error("认证失败", e);
} catch (VllmApiException e) {
    // API 调用失败
    log.error("API 调用失败，状态码: {}, 响应: {}", e.getStatusCode(), e.getResponseBody());
} catch (VllmException e) {
    // 其他异常
    log.error("SDK 异常", e);
}
```

## 资源管理

VllmClient 实现了 AutoCloseable 接口，建议使用 try-with-resources：

```java
try (VllmClient client = VllmClient.create("http://localhost:8000")) {
    // 使用客户端
} // 自动关闭资源
```

## 许可证

Apache License 2.0

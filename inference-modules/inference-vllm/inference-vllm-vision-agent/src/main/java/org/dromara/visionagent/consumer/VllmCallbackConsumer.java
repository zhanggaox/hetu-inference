package org.dromara.visionagent.consumer;

import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.redis.utils.RedisUtils;
import org.dromara.visionagent.domain.bo.VllmCallbackMessage;
import org.dromara.visionagent.domain.vo.DetectionBoxVo;
import org.dromara.visionagent.domain.vo.VllmSingleResultCallbackVo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * VLLM检测结果回调消费者
 * 单线程串行处理Redis队列中的回调消息，避免CPU资源耗尽
 *
 * @author zhanggaoxue
 * @since 2026-04-21
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VllmCallbackConsumer implements CommandLineRunner {

    @Value("${public-network.minio}")
    private String minioHost;

    @Value("${engine.id}")
    private String engineId;

    /**
     * Redis MQ 队列名称
     */
    private static final String CALLBACK_QUEUE_KEY = "vllm:callback:queue";

    /**
     * 阻塞等待超时时间（秒）
     */
    private static final int BLOCK_TIMEOUT_SECONDS = 5;

    @Override
    public void run(String... args) {
        // 启动单线程消费循环
        Thread consumerThread = new Thread(this::consumeLoop, "vllm-callback-consumer");
        consumerThread.setDaemon(true);
        consumerThread.start();
        log.info("VLLM回调消费者已启动，监听队列: {}", CALLBACK_QUEUE_KEY);
    }

    /**
     * 消费循环 - 单线程串行处理
     */
    private void consumeLoop() {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                // 从Redis队列读取所有元素
                @SuppressWarnings("unchecked")
                java.util.List<String> result = (java.util.List<String>) (java.util.List<?>) RedisUtils.getClient()
                    .getList(CALLBACK_QUEUE_KEY)
                    .readAll();

                if (result == null || result.isEmpty()) {
                    // 队列为空，休眠等待
                    Thread.sleep(BLOCK_TIMEOUT_SECONDS * 1000L);
                    continue;
                }

                // 获取并移除第一个元素（从左侧弹出）
                String messageJson = result.get(0);
                RedisUtils.getClient().getList(CALLBACK_QUEUE_KEY).remove(messageJson);

                // 解析消息
                VllmCallbackMessage message = JsonUtils.parseObject(messageJson, VllmCallbackMessage.class);
                if (message == null) {
                    log.error("回调消息解析失败: {}", messageJson);
                    continue;
                }

                log.info("开始处理VLLM回调消息: taskLineId={}, detectionCount={}",
                    message.getTaskLineId(), message.getDetectionCount());

                // 执行回调
                processCallback(message);

                log.info("VLLM回调消息处理成功: taskLineId={}", message.getTaskLineId());

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                log.warn("VLLM回调消费者被中断");
                break;
            } catch (Exception e) {
                log.error("VLLM回调消费者异常", e);
                // 发生异常时短暂休眠，避免频繁重试
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    /**
     * 处理单个回调
     *
     * @param message 回调消息
     */
    private void processCallback(VllmCallbackMessage message) {
        if (message.getCallbackUrl() == null || message.getCallbackUrl().isEmpty()) {
            log.debug("回调URL为空，跳过回调: taskLineId={}", message.getTaskLineId());
            return;
        }

        try {
            // 组装回调数据
            VllmSingleResultCallbackVo callback = new VllmSingleResultCallbackVo();
            callback.setTaskId(message.getTaskId());
            callback.setEngineId(message.getEngineId());
            callback.setBusinessId(message.getBusinessId());
            callback.setTaskLineId(message.getTaskLineId());
            callback.setOriginalFileUrl(message.getOriginalFileUrl());
            callback.setPrompt(message.getPrompt());
            callback.setCallerId(message.getCallerId());
            callback.setExt1(message.getExt1());
            callback.setExt2(message.getExt2());

            callback.setAnalyzeType(0);
            callback.setAuditType(0);
            callback.setEngineId(engineId);

            // 设置事件时间
            if (message.getTimestamp() != null) {
                callback.setEventTime(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss")
                    .format(new Date(message.getTimestamp())));
            }

            // 如果有处理后的图片，生成URL
            if (message.getProcessedImageOssId() != null) {
                callback.setProcessedImageUrl(String.format("%s/%d", minioHost, message.getProcessedImageOssId()));
            }

            // 将检测框转换为 violationData 结构
            if (message.getDetectionBoxes() != null && !message.getDetectionBoxes().isEmpty()) {
                List<VllmSingleResultCallbackVo.ViolationData> violationDataList = new ArrayList<>();

                // 按标签分组
                Map<String, List<DetectionBoxVo>> groupedByLabel = message.getDetectionBoxes().stream()
                    .collect(Collectors.groupingBy(DetectionBoxVo::getLabelName));

                for (Map.Entry<String, List<DetectionBoxVo>> entry : groupedByLabel.entrySet()) {
                    String labelName = entry.getKey();
                    List<DetectionBoxVo> boxes = entry.getValue();

                    VllmSingleResultCallbackVo.ViolationData violationData = new VllmSingleResultCallbackVo.ViolationData();
                    // sceneId 和 sceneName 可以根据实际需求设置，这里暂时使用标签名
                    violationData.setSceneName(labelName);

                    // 转换检测框为 detail
                    List<VllmSingleResultCallbackVo.ViolationDataDetailParam> details = new ArrayList<>();
                    for (DetectionBoxVo box : boxes) {
                        VllmSingleResultCallbackVo.ViolationDataDetailParam detail = new VllmSingleResultCallbackVo.ViolationDataDetailParam();
                        // rect: [x1, y1, x2, y2] XYXY格式坐标，转换为整数
                        detail.setRect(Arrays.asList(
                            Math.round(box.getX1()),
                            Math.round(box.getY1()),
                            Math.round(box.getX2()),
                            Math.round(box.getY2())
                        ));
                        detail.setScore(box.getScore());
                        detail.setDetectionId(box.getDetectionId());
                        details.add(detail);
                    }

                    violationData.setDetail(details);
                    violationDataList.add(violationData);
                }

                callback.setViolationData(violationDataList);
            }

            // 发送HTTP POST请求
            log.info("发送VLLM单帧回调: taskLineId={}, url={}",
                message.getTaskLineId(), message.getCallbackUrl());

            HttpResponse response = HttpUtil.createPost(message.getCallbackUrl())
                .body(JsonUtils.toJsonString(callback))
                .timeout(30000) // 30秒超时
                .execute();

            log.info("VLLM单帧回调响应: taskLineId={}, status={}, body={}",
                message.getTaskLineId(), response.getStatus(), response.body());

        } catch (Exception e) {
            log.error("VLLM单帧回调失败: taskLineId={}, url={}",
                message.getTaskLineId(), message.getCallbackUrl(), e);
            // 不抛出异常，避免消息丢失
            // TODO: 可以考虑将失败的消息记录到数据库或死信队列
        }
    }
}

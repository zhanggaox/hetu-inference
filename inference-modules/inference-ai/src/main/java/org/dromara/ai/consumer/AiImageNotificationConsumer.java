package org.dromara.ai.consumer;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.domain.MinioStorage;
import org.dromara.ai.domain.vo.AlgorithmResultVo;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.ProcessingResult;
import org.dromara.ai.enumeration.ImageTaskStatus;
import org.dromara.ai.event.AiImageNotificationMessage;
import org.dromara.ai.mapper.ImageProcessingTaskMapper;
import org.dromara.ai.plugin.AiPlugin;
import org.dromara.ai.plugin.PluginManager;
import org.dromara.ai.service.IAsyncNotificationService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.IMinioService;
import org.dromara.ai.service.ISceneService;
import org.dromara.ai.service.IVideoTaskLogService;
import org.dromara.ai.service.impl.MergeDrawResultService;
import org.dromara.ai.util.MinioUrlParserUtils;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.oss.constant.InferenceConstant;
import org.dromara.common.redis.utils.RedisUtils;
import org.redisson.api.RBlockingQueue;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

/**
 * AI图片通知消息消费者
 * 从Redis队列中获取并处理AI图片分析告警消息
 *
 * @author zhanggaoxue
 * @since 2026-01-28
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiImageNotificationConsumer implements EnvironmentAware {

    private Environment env;

    @Value("${algorithm.runtime.notify.redis.image-queue-key:ai:image:notification:queue}")
    private String defaultQueueKey;

    @Value("${algorithm.runtime.notify.redis.enabled:false}")
    private boolean running;

    private ExecutorService consumerExecutor;
    private Thread consumerThread;

    private final ICameraService cameraService;
    private final IMinioService minioService;
    private final IAsyncNotificationService notificationService;
    private final MergeDrawResultService mergeDrawResultService;
    private final IVideoTaskLogService videoTaskLogService;
    private final ImageProcessingTaskMapper imageProcessingTaskMapper;
    private final ISceneService sceneService;
    private final PluginManager pluginManager;

    @Override
    public void setEnvironment(Environment environment) {
        this.env = environment;
    }

    @PostConstruct
    public void start() {
        if (running) {
            consumerExecutor = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "AiImageNotificationConsumer-Thread");
                t.setDaemon(false); // 防止主线程退出时被终止
                return t;
            });

            consumerThread = new Thread(this::consumeMessages, "AiImageNotificationConsumer");
            consumerThread.setDaemon(false);
            consumerThread.start();

            log.info("AI图片通知消息消费者已启动，队列键: {}", getQueueKey());
        }
    }

    @PreDestroy
    public void stop() {
        if (running) {
            running = false;

            // 中断消费线程
            if (consumerThread != null) {
                consumerThread.interrupt();
            }

            // 关闭执行器
            if (consumerExecutor != null) {
                consumerExecutor.shutdown();
            }

            log.info("AI图片通知消息消费者已停止");
        }
    }

    /**
     * 消息消费主循环
     */
    private void consumeMessages() {
        String queueKey = getQueueKey();
        log.info("开始监听Redis队列: {}", queueKey); // Changed from AI视频 to AI图片

        while (running) {
            try {
                RBlockingQueue<String> queue = RedisUtils.getClient().getBlockingQueue(queueKey);

                // 阻塞式获取消息，带超时时间避免无限阻塞
                String messagePayload = queue.poll();

                if (messagePayload != null) {
                    // 异步处理消息，避免阻塞队列消费
                    consumerExecutor.submit(() -> processMessage(messagePayload));
                } else {
                    // 如果没有消息，短暂休眠避免CPU占用过高
                    Thread.sleep(100);
                }

            } catch (InterruptedException e) {
                // 线程被中断，正常退出
                log.info("AI图片通知消费者线程被中断，准备退出...");
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                log.error("消费AI图片通知消息时发生异常", e);
                try {
                    // 发生异常时短暂休眠，避免频繁重试
                    Thread.sleep(1000);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }

        log.info("AI图片通知消息消费者循环已退出");
    }

    /**
     * 处理单条消息
     *
     * @param messagePayload 消息负载
     */
    private void processMessage(String messagePayload) {
        try {
            log.debug("开始处理AI图片通知消息: {}", messagePayload);

            // 反序列化消息
            AiImageNotificationMessage message = JsonUtils.parseObject(messagePayload, AiImageNotificationMessage.class);

            if (message == null) {
                log.warn("无法解析AI图片通知消息，内容为空: {}", messagePayload);
                return;
            }

            // 执行具体的业务逻辑处理
            handleMessage(message);

            log.debug("AI图片通知消息处理完成: taskId={}, cameraId={}",
                message.getTaskId(), message.getCameraId());

        } catch (Exception e) {
            log.error("处理AI图片通知消息时发生异常，消息内容: {}", messagePayload, e);
        }
    }

    /**
     * 处理AI图片通知消息的具体业务逻辑
     *
     * @param message AI图片通知消息
     */
    private void handleMessage(AiImageNotificationMessage message) {
        String cameraId = message.getCameraId();
        Long taskId = message.getTaskId();
        AnalysisResultVo originalResult = message.getResult(); // 已经是 Server 级别的结果
        byte[] imageBytes = message.getImageBytes();
        byte[] traceabilityImageBytes = message.getTraceabilityImage();
        Integer frameNumber = message.getFrameNumber();

        try {
            // 如果没有图片数据，跳过图片处理
            if (imageBytes == null || imageBytes.length == 0) {
                log.info("跳过图片处理（无图片数据）: taskId={}, frame={}", taskId, frameNumber);
                return;
            }

            try (ByteArrayInputStream bais = new ByteArrayInputStream(imageBytes)) {
                ProcessingResult processingResult = null;
                String traceabilityImageUrl = null;
                String processedImageUrl = null;

                CameraVo camera = cameraService.getCameraById(cameraId);
                ImageProcessingTask task = imageProcessingTaskMapper.selectById(taskId);
                AlgorithmResultVo.Result result = new AlgorithmResultVo.Result();

                // 判断结果是否存在插件化场景，有则走插件后处理逻辑
                List<Long> sceneIds = originalResult.getBoxes().stream().map(AnalysisResultVo.BBox::getSceneId).toList();
                String plugCode = sceneService.existsPluginizedScenes(sceneIds);
                if (plugCode != null) {
                    AiPlugin pluginByCode = pluginManager.getPluginByCode(plugCode);
                    processingResult = pluginByCode.postProcessingHandle(cameraId, taskId, originalResult, bais, traceabilityImageBytes, frameNumber);
                } else {
                    processingResult = new ProcessingResult();
                    // 根据能力合并结果（Server -> Ability）
                    AnalysisResultVo analysisResultVo = mergeDrawResultService.mergeImageResultsByCapability(originalResult, cameraId);
                    if (analysisResultVo != null && !analysisResultVo.getBoxes().isEmpty()) {
                        processingResult.setHasResult(true);
                        processingResult.setAnalysisResult(analysisResultVo);
                        AnalysisResultVo analysisResult = processingResult.getAnalysisResult();
                        if (analysisResult != null && !analysisResult.getBoxes().isEmpty()) {
                            processingResult.setImage(ImageIO.read(bais));
                            if (processingResult.getImage() == null) {
                                log.warn("无法解析图片: taskId={}, frame={}", taskId, frameNumber);
                                return;
                            }

                            // 读取溯源图片
                            if (traceabilityImageBytes != null && traceabilityImageBytes.length > 0) {
                                processingResult.setTraceabilityImage(ImageIO.read(new ByteArrayInputStream(traceabilityImageBytes)));
                            }

                            // 根据能力绘制图，并按照场景 ID 和能力名称绘制标签，包含多边形和掩码
                            processingResult.setProcessedImage(mergeDrawResultService.drawBounding(
                                processingResult.getImage(),
                                analysisResult,
                                Boolean.TRUE.equals(camera.getIsPoly()),
                                Boolean.TRUE.equals(camera.getIsMask()),
                                true));

                            processingResult.setCallBack(true);
                        }
                    }
                }

                if (processingResult != null && Boolean.TRUE.equals(processingResult.getHasResult())) {
                    // 上传服务级别绘制图到 MinIO
                    if (processingResult.getTraceabilityImage() != null) {
                        String processedFileName = taskId + "_" + frameNumber + "_traceability.jpg";

                        traceabilityImageUrl = uploadImageToMinio(
                            InferenceConstant.TRACEABILITY_MINIO_KEY,
                            processingResult.getTraceabilityImage(),
                            cameraId,
                            "images",
                            processedFileName);
                    }

                    // 生成文件名
                    String processedFileName = taskId + "_" + frameNumber + "_ability.jpg";
                    // 上传能力级别处理后的图片到 MinIO
                    if (processingResult.getProcessedImage() != null) {
                        processedImageUrl = uploadImageToMinio(
                            InferenceConstant.PROCESSED_MINIO_KEY,
                            processingResult.getProcessedImage(),
                            cameraId,
                            "images",
                            processedFileName);
                    }

                    AnalysisResultVo analysisResult = processingResult.getAnalysisResult();
                    if (analysisResult.getBoxes() != null)
                        result.setBoxes(
                            analysisResult.getBoxes().stream()
                                .map(box -> {
                                        return AlgorithmResultVo.BBox.builder()
                                            .x1(box.getX1())
                                            .y1(box.getY1())
                                            .x2(box.getX2())
                                            .y2(box.getY2())
                                            .confidence(box.getConfidence())
                                            .classId(box.getClassId())
                                            .className(box.getClassName())
                                            .sceneId(box.getSceneId())
                                            .build();
                                    }
                                ).collect(Collectors.toList())
                        );

                    if (analysisResult.getPolys() != null)
                        result.setPolys(
                            analysisResult.getPolys().stream()
                                .map(poly -> {
                                    // 根据摄像头ID、class_id查找对应的服务
                                    return AlgorithmResultVo.Polygon.builder()
                                        .points(poly.getPoints().stream().map(point -> AlgorithmResultVo.Point.builder().x(point.getX()).y(point.getY()).build()).collect(Collectors.toList()))
                                        .confidence(poly.getConfidence())
                                        .classId(poly.getClassId())
                                        .className(poly.getClassName())
                                        .sceneId(poly.getSceneId())
                                        .build();
                                }).collect(Collectors.toList())
                        );

                    if (analysisResult.getMaskArea() != null)
                        result.setMaskArea(
                            AlgorithmResultVo.MaskAreaInfo.builder()
                                .overallRatio(analysisResult.getMaskArea().getOverallRatio())
                                .perClassRatios(analysisResult.getMaskArea().getPerClassRatios())
                                .perInstanceRatios(analysisResult.getMaskArea().getPerInstanceRatios())
                                .build()
                        );

                    if (analysisResult.getImageSize() != null)
                        result.setImageSize(
                            AlgorithmResultVo.ImageSize.builder()
                                .width(analysisResult.getImageSize().getWidth())
                                .height(analysisResult.getImageSize().getHeight())
                                .build()
                        );

                    result.setTimestamp(analysisResult.getTimestamp());
                    result.setCameraId(cameraId);
                    result.setCustom(camera.getCustom());
                    result.setOriginalImageUrl(task.getOriginalImageUrl());
                    result.setProcessedImageUrl(processedImageUrl);
                    result.setTaskId(taskId);

                    task.setProcessedImageUrl(processedImageUrl);
                    task.setProcessedImageName(processedFileName);
                    task.setLocalImageUrl(task.getLocalImageUrl());
                    task.setComparisonLocalImageUrl(task.getComparisonLocalImageUrl());
                    task.setTraceabilityImageUrl(traceabilityImageUrl);
                    task.setAnalysisResult(JsonUtils.toJsonString(result));
                    task.setTaskStatus(ImageTaskStatus.COMPLETED);
                    task.setErrorMessage(null);
                    task.setRetryCount(0);
                    task.setNextRetryTime(null);

                    // 异步通知
                    if (!originalResult.getBoxes().isEmpty()) {
                        // 批量静态分析中的图片，使用专用回调方法
                        if (task.getBatchTaskItemId() != null) {
                            notificationService.notifyDownstreamForBatchAnalysis(task);
                        } else {
                            notificationService.notifyDownstream(task);
                        }
                    } else {
                        imageProcessingTaskMapper.update(null,
                            Wrappers.<ImageProcessingTask>lambdaUpdate()
                                .eq(ImageProcessingTask::getTaskId, task.getTaskId())
                                .set(ImageProcessingTask::getLocalImageUrl, task.getLocalImageUrl())
                                .set(ImageProcessingTask::getTraceabilityImageUrl, task.getTraceabilityImageUrl())
                                .set(ImageProcessingTask::getProcessedImageUrl, task.getProcessedImageUrl())
                                .set(ImageProcessingTask::getProcessedImageName, task.getProcessedImageName())
                                .set(ImageProcessingTask::getAnalysisResult, task.getAnalysisResult())
                                .set(ImageProcessingTask::getTaskStatus, task.getTaskStatus())
                                .set(ImageProcessingTask::getErrorMessage, task.getErrorMessage())
                                .set(ImageProcessingTask::getRetryCount, task.getRetryCount())
                                .set(ImageProcessingTask::getNextRetryTime, task.getNextRetryTime()));

                    }
                }
            }
        } catch (Exception e) {
            log.error("保存分析日志时发生异常: taskId={}", taskId, e);
        }
    }

    private String uploadImageToMinio(String configKey, BufferedImage bufferedImage, String cameraId, String accessTypePrefix, String fileName) {
        try {
            MinioStorage storage = minioService.uploadFile(
                configKey,
                bufferedImage,
                accessTypePrefix,
                cameraId,
                fileName
            );

            return MinioUrlParserUtils.buildUrl(configKey, storage.getBucketName(), storage.getObjectName());
        } catch (Exception e) {
            log.error("上传图片到MinIO失败: {}", e.getMessage(), e);
            return null;
        }
    }

    /**
     * 获取队列键，优先从环境配置获取，否则使用默认值
     *
     * @return 队列键
     */
    private String getQueueKey() {
        if (env != null) {
            return env.getProperty("algorithm.runtime.notify.redis.image-queue-key", defaultQueueKey);
        }
        return defaultQueueKey;
    }

    /**
     * 获取当前消费者运行状态
     *
     * @return 运行状态
     */
    public boolean isRunning() {
        return running;
    }


}

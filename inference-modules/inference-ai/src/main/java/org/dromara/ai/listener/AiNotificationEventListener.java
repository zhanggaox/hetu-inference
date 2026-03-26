package org.dromara.ai.listener;

import cn.hutool.core.date.DateUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.oss.constant.InferenceConstant;
import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.domain.MinioStorage;
import org.dromara.ai.domain.VideoTaskLog;
import org.dromara.ai.domain.vo.AlgorithmResultVo;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.enumeration.ImageTaskStatus;
import org.dromara.ai.event.AiImageNotificationEvent;
import org.dromara.ai.event.AiVideoNotificationEvent;
import org.dromara.ai.mapper.ImageProcessingTaskMapper;
import org.dromara.ai.plugin.PluginManager;
import org.dromara.ai.service.IAsyncNotificationService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.IMinioService;
import org.dromara.ai.service.ISceneService;
import org.dromara.ai.service.IVideoTaskLogService;
import org.dromara.ai.service.impl.MergeDrawResultService;
import org.dromara.ai.util.MinioUrlParserUtils;
import org.dromara.common.json.utils.JsonUtils;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Date;
import java.util.stream.Collectors;

/**
 * AiNotificationEventListener
 *
 * @author zhanggaoxue
 * @since 2025-10-20  14:32:43
 */
@Deprecated
@Slf4j
@RequiredArgsConstructor
public class AiNotificationEventListener {
    private final ICameraService cameraService;
    private final IMinioService minioService;
    private final IAsyncNotificationService notificationService;
    private final MergeDrawResultService mergeDrawResultService;
    private final IVideoTaskLogService videoTaskLogService;
    private final ImageProcessingTaskMapper imageProcessingTaskMapper;
    private final ISceneService sceneService;
    private final PluginManager pluginManager;


    @Async
    @EventListener(AiImageNotificationEvent.class)
    public void handleImageNotificationEvent(AiImageNotificationEvent event) {
        String cameraId = event.getCameraId();
        Long taskId = event.getTaskId();
        AnalysisResultVo imageResult = event.getResult();
        byte[] imageBytes = event.getImageBytes();
        String localImageUrl = event.getLocalImageUrl();
        String comparisonLocalImageUrl = event.getComparisonLocalImageUrl();
        String traceabilityImageUrl = event.getTraceabilityImageUrl();

        CameraVo camera = cameraService.getCameraById(cameraId);
        ImageProcessingTask task = imageProcessingTaskMapper.selectById(taskId);

        AlgorithmResultVo.Result result = new AlgorithmResultVo.Result();

        AnalysisResultVo analysisResult = mergeDrawResultService.mergeImageResultsByCapability(imageResult, cameraId);

        if (analysisResult != null && !analysisResult.getBoxes().isEmpty()) {

            BufferedImage comparisonImage;
            try (ByteArrayInputStream bais = new ByteArrayInputStream(imageBytes)) {
                comparisonImage = ImageIO.read(bais);
                if (comparisonImage == null) comparisonImage = createBlankImage(640, 480);
            } catch (Exception ex) {
                comparisonImage = createBlankImage(640, 480);
            }

            BufferedImage processedImage = mergeDrawResultService.drawBounding(
                comparisonImage,
                analysisResult,
                Boolean.TRUE.equals(camera.getIsPoly()),
                Boolean.TRUE.equals(camera.getIsMask()),
                true);

            String processedFileName = analysisResult.getTaskId() + "_" + analysisResult.getFrameId() + ".jpg";

            String processedImageUrl = uploadImageToMinio(
                InferenceConstant.PROCESSED_MINIO_KEY,
                processedImage,
                cameraId,
                "images",
                processedFileName);

            result.setProcessedImageUrl(processedImageUrl);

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

            task.setProcessedImageUrl(processedImageUrl);
            task.setProcessedImageName(processedFileName);
        }

        result.setCameraId(task.getCameraId());
        result.setCustom(camera.getCustom());
        task.setLocalImageUrl(localImageUrl);
        task.setComparisonLocalImageUrl(comparisonLocalImageUrl);
        task.setTraceabilityImageUrl(traceabilityImageUrl);
        task.setAnalysisResult(JsonUtils.toJsonString(result));
        task.setTaskStatus(ImageTaskStatus.COMPLETED);
        task.setErrorMessage(null);
        task.setRetryCount(0);
        task.setNextRetryTime(null);

        // 异步通知
        if (analysisResult != null && !analysisResult.getBoxes().isEmpty()) {
            notificationService.notifyDownstream(task);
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


    @Async
    @EventListener(AiVideoNotificationEvent.class)
    public void handleVideoNotificationEvent(AiVideoNotificationEvent event) throws IOException {
        String cameraId = event.getCameraId();
        Long taskId = event.getTaskId();
        AnalysisResultVo originalResult = event.getResult(); // 已经是 Server 级别的结果
        byte[] imageBytes = event.getImageBytes();
        byte[] traceabilityImageBytes = event.getTraceabilityImage();
        Integer frameNumber = event.getFrameNumber();

        try {
            // 如果没有图片数据，跳过图片处理
            if (imageBytes == null || imageBytes.length == 0) {
                log.info("跳过图片处理（无图片数据）: taskId={}, frame={}", taskId, frameNumber);
                return;
            }

            try (ByteArrayInputStream bais = new ByteArrayInputStream(imageBytes)) {
                // 根据能力合并结果（Server -> Ability）
                AnalysisResultVo analysisResult = mergeDrawResultService.mergeImageResultsByCapability(originalResult, cameraId);
                CameraVo camera = cameraService.getCameraById(cameraId);

                if (analysisResult != null && !analysisResult.getBoxes().isEmpty()) {
                    BufferedImage image = ImageIO.read(bais);
                    if (image == null) {
                        log.warn("无法解析图片: taskId={}, frame={}", taskId, frameNumber);
                        return;
                    }

                    // 读取溯源图片
                    BufferedImage traceabilityImage = null;
                    if (traceabilityImageBytes != null && traceabilityImageBytes.length > 0) {
                        traceabilityImage = ImageIO.read(new ByteArrayInputStream(traceabilityImageBytes));
                    }

                    // 上传原始图到 MinIO
                    String originalImageUrl = uploadImageToMinio(
                        InferenceConstant.ORIGINAL_MINIO_KEY,
                        image,
                        cameraId,
                        "streams",
                        String.format("frame_%08d.jpg", frameNumber));

                    // 上传服务级别绘制图到 MinIO（已经在推流中绘制了 Server 名称）
                    String traceabilityImageUrl = null;
                    if (traceabilityImage != null) {
                        traceabilityImageUrl = uploadImageToMinio(
                            InferenceConstant.TRACEABILITY_MINIO_KEY,
                            traceabilityImage,
                            cameraId,
                            "streams",
                            String.format("frame_%08d_server.jpg", frameNumber));
                    }

                    // 根据能力绘制图，并按照场景 ID 和能力名称绘制标签，包含多边形和掩码
                    BufferedImage processedImage = mergeDrawResultService.drawBounding(
                        image,
                        analysisResult,
                        Boolean.TRUE.equals(camera.getIsPoly()),
                        Boolean.TRUE.equals(camera.getIsMask()),
                        true);

                    // 生成文件名
                    String processedFileName = taskId + "_" + frameNumber + "_ability.jpg";

                    // 上传能力级别处理后的图片到 MinIO
                    String processedImageUrl = uploadImageToMinio(
                        InferenceConstant.PROCESSED_MINIO_KEY,
                        processedImage,
                        cameraId,
                        "streams",
                        processedFileName);

                    // 记录视频任务日志（将 Ability 级别转换为 Scene 级别）
                    VideoTaskLog taskLog = createVideoTaskLog(
                        originalResult,
                        analysisResult,
                        originalImageUrl,
                        traceabilityImageUrl,
                        processedImageUrl,
                        processedFileName,
                        cameraId);

                    // 异步通知（会在内部将 Ability 匹配到 Scene）
                    notificationService.notifyDownstream(taskLog);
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

    private VideoTaskLog createVideoTaskLog(AnalysisResultVo originalResult, AnalysisResultVo result, String originalImageUrl,
                                            String traceabilityImageUrl, String processedImageUrl,
                                            String processedFileName, String cameraId) {
        VideoTaskLog taskLog = new VideoTaskLog();
        // 根据实际的 VideoTaskLog 结构设置字段
        taskLog.setVTaskId(Long.valueOf(result.getTaskId()));
        taskLog.setCameraId(result.getCameraId());
        taskLog.setOriginalImageUrl(originalImageUrl);
        taskLog.setTraceabilityImageUrl(traceabilityImageUrl);
        taskLog.setProcessedImageUrl(processedImageUrl);
        taskLog.setProcessedImageName(processedFileName);
        taskLog.setFrameId(result.getFrameId());
        taskLog.setLogTime(new Date());

        AlgorithmResultVo.Result analysisResult = new AlgorithmResultVo.Result();
        analysisResult.setTaskId(Long.valueOf(result.getTaskId()));
        analysisResult.setProcessedImageUrl(processedImageUrl);
        analysisResult.setTimestamp(DateUtil.date().getTime());
        analysisResult.setCameraId(result.getCameraId());
        analysisResult.setOriginalImageUrl(originalImageUrl);

        // 将 Ability 级别的 Boxes 匹配到所属的 Scene
        if (result.getBoxes() != null)
            analysisResult.setBoxes(
                result.getBoxes().stream()
                    .map(box -> {
                        // box.getClassId() 现在是 abilityId，需要找到对应的 sceneId
                        Long sceneId = box.getSceneId(); // sceneId 已经在 box 中
                        return AlgorithmResultVo.BBox.builder()
                            .x1(box.getX1())
                            .y1(box.getY1())
                            .x2(box.getX2())
                            .y2(box.getY2())
                            .confidence(box.getConfidence())
                            .classId(box.getClassId()) // abilityId
                            .className(box.getClassName()) // ability name
                            .sceneId(sceneId) // scene ID
                            .build();
                    }).collect(Collectors.toList())
            );

        // 处理多边形
        if (result.getPolys() != null)
            analysisResult.setPolys(
                result.getPolys().stream()
                    .map(poly -> {
                        Long sceneId = poly.getSceneId();
                        return AlgorithmResultVo.Polygon.builder()
                            .points(poly.getPoints().stream()
                                .map(point -> AlgorithmResultVo.Point.builder()
                                    .x(point.getX())
                                    .y(point.getY())
                                    .build())
                                .collect(Collectors.toList()))
                            .confidence(poly.getConfidence())
                            .classId(poly.getClassId()) // abilityId
                            .className(poly.getClassName()) // ability name
                            .sceneId(sceneId)
                            .build();
                    }).collect(Collectors.toList())
            );

        // 处理掩码区域
        if (result.getMaskArea() != null)
            analysisResult.setMaskArea(
                AlgorithmResultVo.MaskAreaInfo.builder()
                    .overallRatio(result.getMaskArea().getOverallRatio())
                    .perClassRatios(result.getMaskArea().getPerClassRatios())
                    .perInstanceRatios(result.getMaskArea().getPerInstanceRatios())
                    .build()
            );

        if (result.getImageSize() != null)
            analysisResult.setImageSize(
                AlgorithmResultVo.ImageSize.builder()
                    .width(result.getImageSize().getWidth())
                    .height(result.getImageSize().getHeight())
                    .build()
            );

        taskLog.setAnalysisResultMap(analysisResult);
        taskLog.setOriginalResult(JsonUtils.toJsonString(originalResult));

        videoTaskLogService.saveVideoTaskLog(taskLog);
        return taskLog;
    }

    private BufferedImage createBlankImage(int w, int h) {
        return new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
    }
}

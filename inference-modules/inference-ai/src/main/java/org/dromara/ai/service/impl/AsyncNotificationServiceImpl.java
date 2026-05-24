package org.dromara.ai.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.date.DateUtil;
import cn.hutool.http.HttpResponse;
import cn.hutool.http.HttpUtil;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.config.EngineProperties;
import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.domain.VideoTaskLog;
import org.dromara.ai.domain.vo.AlgorithmResultVo;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.ResultCallBackVo;
import org.dromara.ai.domain.vo.SceneVo;
import org.dromara.ai.enumeration.AnalyzeType;
import org.dromara.ai.enumeration.AuditType;
import org.dromara.ai.mapper.ImageProcessingTaskMapper;
import org.dromara.ai.mapper.SceneMapper;
import org.dromara.ai.mapper.VideoTaskLogMapper;
import org.dromara.ai.plugin.PluginManager;
import org.dromara.ai.service.IAsyncNotificationService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.ISceneService;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.core.utils.URLUtils;
import org.dromara.common.json.utils.JsonUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * AsyncNotificationServiceImpl
 *
 * @author zhanggaoxue
 * @since 2025-08-19  11:41:26
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AsyncNotificationServiceImpl implements IAsyncNotificationService {

    private final ICameraService cameraService;
    private final EngineProperties engineProperties;
    private final ImageProcessingTaskMapper imageTaskMapper;
    private final VideoTaskLogMapper videoTaskLogMapper;
    private final ISceneService sceneService;
    private final SceneMapper sceneMapper;
    private final PluginManager pluginManager;

    @Value("${public-network.minio}")
    private String minioHost;

    @Async
    @Override
    public void notifyDownstream(ImageProcessingTask task) {
        CameraVo cameraVo = cameraService.getCameraById(task.getCameraId());
        ResultCallBackVo callBack = new ResultCallBackVo();
        HttpResponse response = null;
        try {
            if (StringUtils.isNotBlank(cameraVo.getCallbackUrl())) {

                // 组装回调数据
                callBack.setTaskId(task.getTaskId());
                callBack.setEngineId(engineProperties.getId());
                callBack.setCameraId(cameraVo.getCameraId());
                callBack.setCameraName(cameraVo.getCameraName());
                callBack.setOriginalImageUrl(URLUtils.replaceWithHost(task.getLocalImageUrl(), minioHost));
                // 根据原图url，生成原图名称
                callBack.setOriginalImageName(task.getLocalImageUrl().substring(task.getLocalImageUrl().lastIndexOf("/") + 1));
                callBack.setComparisonImageUrl(URLUtils.replaceWithHost(task.getComparisonLocalImageUrl(), minioHost));
                callBack.setProcessedImageUrl(URLUtils.replaceWithHost(task.getProcessedImageUrl(), minioHost));
                callBack.setProcessedImageName(task.getProcessedImageName());

                // 将时间戳转为时间字符串
                String timeStr = Instant.ofEpochMilli(DateUtil.date().getTime())
                    .atZone(ZoneId.of("Asia/Shanghai"))
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
                callBack.setImageTime(timeStr);
                callBack.setEventTime(timeStr);
                callBack.setAnalyzeType(AnalyzeType.STATIC_MEDIA);
                callBack.setAuditType(AuditType.AUTO);
                callBack.setCustom(cameraVo.getCustom());
                callBack.setImageExt(task.getImageExt());

                // todo 获取原始对比图，从图片中获取经纬度

                if (task.getAnalysisResultMap() != null) {
                    // 框
                    if (task.getAnalysisResultMap().getBoxes() != null) {
                        // 将task.getAnalysisResultMap().getBoxes() 根据sceneId分组
                        Map<Long, List<AlgorithmResultVo.BBox>> boxesBySceneId = task.getAnalysisResultMap().getBoxes()
                            .stream()
                            .collect(Collectors.groupingBy(AlgorithmResultVo.BBox::getSceneId));
                        List<ResultCallBackVo.ViolationData> violationData = new ArrayList<>();

                        boxesBySceneId.forEach((sceneId, boxes) -> {
                            SceneVo sceneVo = sceneService.queryById(sceneId);

                            if (sceneVo != null) {
                                ResultCallBackVo.ViolationData vData = new ResultCallBackVo.ViolationData();
                                vData.setSceneId(sceneVo.getSceneId());
                                vData.setSceneName(sceneVo.getName());

                                vData.setDetail(boxes.stream().map(box -> {
                                    ResultCallBackVo.ViolationDataDetailParam detailParam = new ResultCallBackVo.ViolationDataDetailParam();
                                    detailParam.setRect(List.of(box.getX1().intValue(), box.getY1().intValue(), box.getX2().intValue(), box.getY2().intValue()));
                                    return detailParam;
                                }).collect(Collectors.toList()));
                                violationData.add(vData);
                            }
                        });

                        callBack.setViolationData(violationData);
                    }

                    // 多边形
                    if (task.getAnalysisResultMap().getPolys() != null) {
                        // 按sceneId分组处理多边形
                        Map<Long, List<AlgorithmResultVo.Polygon>> polysBySceneId = task.getAnalysisResultMap().getPolys()
                            .stream()
                            .collect(Collectors.groupingBy(AlgorithmResultVo.Polygon::getSceneId));

                        List<ResultCallBackVo.Polygon> polygonData = new ArrayList<>();

                        polysBySceneId.forEach((sceneId, polys) -> {
                            SceneVo sceneVo = sceneService.queryById(sceneId);

                            if (sceneVo != null) {
                                polys.forEach(poly -> {
                                    ResultCallBackVo.Polygon polygon = new ResultCallBackVo.Polygon();
                                    polygon.setSceneId(sceneVo.getSceneId());
                                    polygon.setSceneName(sceneVo.getName());
                                    polygon.setPoints(BeanUtil.copyToList(poly.getPoints(), ResultCallBackVo.Point.class));
                                    polygonData.add(polygon);
                                });
                            }
                        });

                        callBack.setPolygonData(polygonData);
                    }

                    // 掩码占比
                    if (task.getAnalysisResultMap().getMaskArea() != null) {
                        AlgorithmResultVo.MaskAreaInfo maskArea = task.getAnalysisResultMap().getMaskArea();

                        // 处理每类比例，按sceneId分组
                        Map<Long, List<AnalysisResultVo.PerClassRatios>> ratiosBySceneId = new HashMap<>();
                        if (maskArea.getPerClassRatios() != null) {
                            ratiosBySceneId = maskArea.getPerClassRatios()
                                .stream()
                                .collect(Collectors.groupingBy(AnalysisResultVo.PerClassRatios::getSceneId));
                        }

                        List<ResultCallBackVo.PerClassRatios> perClassRatiosList = new ArrayList<>();
                        ratiosBySceneId.forEach((sceneId, ratios) -> {
                            SceneVo sceneVo = sceneService.queryById(sceneId);

                            if (sceneVo != null) {
                                ratios.forEach(ratio -> {
                                    ResultCallBackVo.PerClassRatios perClassRatios = new ResultCallBackVo.PerClassRatios();
                                    perClassRatios.setSceneId(sceneVo.getSceneId());
                                    perClassRatios.setSceneName(sceneVo.getName());
                                    perClassRatios.setRatio(ratio.getRatio());
                                    perClassRatiosList.add(perClassRatios);
                                });
                            }
                        });

                        ResultCallBackVo.MaskAreaInfo maskAreaInfo = new ResultCallBackVo.MaskAreaInfo();
                        maskAreaInfo.setPerClassRatios(perClassRatiosList);
                        maskAreaInfo.setOverallRatio(maskArea.getOverallRatio());
                        maskAreaInfo.setPerInstanceRatios(maskArea.getPerInstanceRatios());
                        callBack.setMaskArea(maskAreaInfo);
                    }

                    if (task.getAnalysisResultMap().getImageSize() != null) {
                        ResultCallBackVo.ImageSize imageSize = new ResultCallBackVo.ImageSize();
                        imageSize.setWidth(task.getAnalysisResultMap().getImageSize().getWidth());
                        imageSize.setHeight(task.getAnalysisResultMap().getImageSize().getHeight());
                        callBack.setImageSize(imageSize);
                    }
                }


                log.info("异步回调下游: cameraId = {}, taskId = {}, callBackUrl = {}", cameraVo.getCameraId(), task.getTaskId(), cameraVo.getCallbackUrl());

                response = HttpUtil.createPost(cameraVo.getCallbackUrl()).body(JsonUtils.toJsonString(callBack)).timeout(-1).execute();
            }

        } catch (Exception e) {
            log.error("异步回调下游失败: cameraId = {}, taskId = {}", cameraVo.getCameraId(), task.getTaskId(), e);
        }

        // 更新任务结果
        imageTaskMapper.update(null,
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
                .set(ImageProcessingTask::getNextRetryTime, task.getNextRetryTime())
                .set(ImageProcessingTask::getCallbackResult, JsonUtils.toJsonString(callBack))
                .set(ImageProcessingTask::getResponseResult, JsonUtils.toJsonString(response)));

        // todo 异步回调下游，同步等待响应结果。若超时未响应，则更新任务回调状态为失败，保存失败结果，以某种形式通知用户

    }

    @Async
    @Override
    public void notifyDownstream(VideoTaskLog taskLog) {
        CameraVo cameraVo = cameraService.getCameraById(taskLog.getCameraId());

        ResultCallBackVo callBack = new ResultCallBackVo();
        HttpResponse response = null;

        try {

            if (StringUtils.isNotBlank(cameraVo.getCallbackUrl())) {

                // 组装回调数据
                callBack.setEngineId(engineProperties.getId());
                callBack.setCameraId(cameraVo.getCameraId());
                callBack.setCameraName(cameraVo.getCameraName());
                callBack.setTaskId(taskLog.getLogId());
                callBack.setOriginalImageUrl(URLUtils.replaceWithHost(taskLog.getOriginalImageUrl(), minioHost));
                callBack.setOriginalImageName(taskLog.getOriginalImageUrl().substring(taskLog.getOriginalImageUrl().lastIndexOf("/") + 1));
                callBack.setProcessedImageUrl(URLUtils.replaceWithHost(taskLog.getProcessedImageUrl(), minioHost));
                callBack.setProcessedImageName(taskLog.getProcessedImageName());

                // 将时间戳转为时间字符串
                callBack.setImageTime(String.valueOf(taskLog.getAnalysisResultMap().getTimestamp()));
                callBack.setEventTime(String.valueOf(taskLog.getAnalysisResultMap().getTimestamp()));
                callBack.setAnalyzeType(AnalyzeType.VIDEO_STREAM);
                callBack.setAuditType(AuditType.AUTO);
                callBack.setCustom(cameraVo.getCustom());

                // 将task.getAnalysisResultMap().getBoxes() 根据sceneId分组
                Optional.ofNullable(taskLog.getAnalysisResultMap().getBoxes()).ifPresent(boxList -> {

                    Map<Long, List<AlgorithmResultVo.BBox>> boxesBySceneId = boxList
                        .stream()
                        .collect(Collectors.groupingBy(AlgorithmResultVo.BBox::getSceneId));

                    List<ResultCallBackVo.ViolationData> violationData = new ArrayList<>();

                    boxesBySceneId.forEach((sceneId, boxes) -> {
                        SceneVo sceneVo = sceneService.queryById(sceneId);

                        if (sceneVo != null) {
                            ResultCallBackVo.ViolationData vData = new ResultCallBackVo.ViolationData();
                            vData.setSceneId(sceneVo.getSceneId());
                            vData.setSceneName(sceneVo.getName());

                            vData.setDetail(boxes.stream().map(box -> {
                                ResultCallBackVo.ViolationDataDetailParam detailParam = new ResultCallBackVo.ViolationDataDetailParam();
                                detailParam.setRect(List.of(box.getX1().intValue(), box.getY1().intValue(), box.getX2().intValue(), box.getY2().intValue()));
                                return detailParam;
                            }).collect(Collectors.toList()));
                            violationData.add(vData);
                        }
                    });

                    callBack.setViolationData(violationData);
                });

                Optional.ofNullable(taskLog.getAnalysisResultMap().getPolys()).ifPresent(polyList -> {
                    // 按sceneId分组处理多边形
                    Map<Long, List<AlgorithmResultVo.Polygon>> polysBySceneId = polyList.stream()
                        .collect(Collectors.groupingBy(AlgorithmResultVo.Polygon::getSceneId));

                    List<ResultCallBackVo.Polygon> polygonData = new ArrayList<>();

                    polysBySceneId.forEach((sceneId, polys) -> {
                        SceneVo sceneVo = sceneService.queryById(sceneId);

                        if (sceneVo != null) {
                            polys.forEach(poly -> {
                                ResultCallBackVo.Polygon polygon = new ResultCallBackVo.Polygon();
                                polygon.setSceneId(sceneVo.getSceneId());
                                polygon.setSceneName(sceneVo.getName());
                                polygon.setPoints(BeanUtil.copyToList(poly.getPoints(), ResultCallBackVo.Point.class));
                                polygonData.add(polygon);
                            });
                        }
                    });

                    callBack.setPolygonData(polygonData);
                });

                Optional.ofNullable(taskLog.getAnalysisResultMap().getMaskArea()).ifPresent(maskArea -> {
                    callBack.setMaskArea(new ResultCallBackVo.MaskAreaInfo());
                    ResultCallBackVo.MaskAreaInfo maskAreaInfo = new ResultCallBackVo.MaskAreaInfo();
                    maskAreaInfo.setPerClassRatios(maskArea.getPerClassRatios()
                        .stream()
                        .map(ratio -> {
                            ResultCallBackVo.PerClassRatios perClassRatios = new ResultCallBackVo.PerClassRatios();
                            perClassRatios.setSceneId(ratio.getSceneId());
                            perClassRatios.setSceneName(ratio.getSceneName());
                            perClassRatios.setRatio(ratio.getRatio());
                            return perClassRatios;
                        })
                        .collect(Collectors.toList())
                    );
                    maskAreaInfo.setOverallRatio(maskArea.getOverallRatio());
                    maskAreaInfo.setPerInstanceRatios(maskArea.getPerInstanceRatios());
                    callBack.setMaskArea(maskAreaInfo);
                });

                Optional.ofNullable(taskLog.getAnalysisResultMap().getImageSize()).ifPresent(imageSize -> {
                    callBack.setImageSize(BeanUtil.copyProperties(imageSize, ResultCallBackVo.ImageSize.class));
                });

                response = HttpUtil.createPost(cameraVo.getCallbackUrl()).body(JsonUtils.toJsonString(callBack)).timeout(-1).execute();

                log.debug("异步回调下游结果: cameraId = {}, taskId = {},  response = {}", cameraVo.getCameraId(), taskLog.getVTaskId(), response);
            }


        } catch (Exception e) {
            log.error("异步回调下游失败: cameraId = {}, taskId = {}, logId = {}", cameraVo.getCameraId(), taskLog.getVTaskId(), taskLog.getLogId(), e);
        }

        videoTaskLogMapper.update(null,
            Wrappers.<VideoTaskLog>lambdaUpdate()
                .eq(VideoTaskLog::getLogId, taskLog.getLogId())
                .set(VideoTaskLog::getCallbackResult, JsonUtils.toJsonString(callBack))
                .set(VideoTaskLog::getResponseResult, JsonUtils.toJsonString(response)));

        // todo 异步回调下游，同步等待响应结果。若超时未响应，则更新任务回调状态为失败，保存失败结果，以某种形式通知用户

    }

    @Async
    @Override
    public void notifyDownstreamForBatchAnalysis(ImageProcessingTask task) {
        // 批量静态分析统一使用图片任务的回调逻辑
        notifyDownstream(task);
    }
}

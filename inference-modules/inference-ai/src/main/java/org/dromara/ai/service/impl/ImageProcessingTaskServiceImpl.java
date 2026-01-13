package org.dromara.ai.service.impl;

import cn.hutool.core.lang.Assert;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.constant.InferenceConstant;
import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.domain.MinioStorage;
import org.dromara.ai.domain.bo.CreateImageProcessingBo;
import org.dromara.ai.domain.bo.TaskInfoBo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.ImageProcessingTaskVo;
import org.dromara.ai.enumeration.AccessType;
import org.dromara.ai.enumeration.CameraStatus;
import org.dromara.ai.enumeration.ImageTaskStatus;
import org.dromara.ai.mapper.ImageProcessingTaskMapper;
import org.dromara.ai.service.IAlgorithmService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.IImageProcessingTaskService;
import org.dromara.ai.service.IMinioService;
import org.dromara.ai.util.MinioUrlParserUtils;
import org.dromara.common.core.utils.DateUtils;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.core.utils.file.FileUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * TaskProcessingServiceImpl
 *
 * @author zhanggaoxue
 * @since 2025-08-19  11:12:51
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ImageProcessingTaskServiceImpl implements IImageProcessingTaskService {

    private final ImageProcessingTaskMapper baseMapper;
    private final IMinioService minioService;
    private final ICameraService cameraService;
    private final IAlgorithmService algorithmService;

    @Value("${task.max-retry:3}")
    private int maxRetry;

    @Value("${task.retry-interval:30}")
    private int retryInterval;

    @Override
    public void createTask(CreateImageProcessingBo request) {
        CameraVo camera = cameraService.getCameraById(request.getCameraId());
        Assert.notNull(camera, "摄像头不存在: " + request.getCameraId());
        Assert.notBlank(request.getImageUrl(), "图片URL不能为空");

        ImageProcessingTask task = new ImageProcessingTask();
        task.setCameraId(request.getCameraId());
        task.setOriginalImageUrl(request.getImageUrl());
        task.setTaskStatus(ImageTaskStatus.PENDING);
        task.setImageExt(request.getImageExt());

        baseMapper.insert(task);
    }

    @Override
    public void createComparisonTask(CreateImageProcessingBo request) {
        CameraVo camera = cameraService.getCameraById(request.getCameraId());
        Assert.notNull(camera, "摄像头不存在: " + request.getCameraId());
        // todo 根据摄像头配置的场景，校验该摄像头是否为违建
        Assert.notBlank(request.getComparisonImageUrl(), "对比图片URL不能为空");

        ImageProcessingTask task = new ImageProcessingTask();
        task.setCameraId(request.getCameraId());
        task.setOriginalImageUrl(request.getImageUrl());
        task.setComparisonImageUrl(request.getComparisonImageUrl());
        task.setTaskStatus(ImageTaskStatus.PENDING);
        task.setImageExt(request.getImageExt());

        baseMapper.insert(task);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void processTask(Long taskId) {
        ImageProcessingTask task = baseMapper.selectById(taskId);
        CameraVo camera = cameraService.getCameraById(task.getCameraId());

        if (!ImageTaskStatus.PENDING.equals(task.getTaskStatus()) && !ImageTaskStatus.RETRY.equals(task.getTaskStatus())) {
            log.warn("任务状态不可处理: taskId={}, status={}", taskId, task.getTaskStatus());
            return;
        }

        if (StringUtils.isBlank(task.getComparisonImageUrl())) {
            // 通用处理
            commonProcessing(taskId, task, camera);
        } else {
            // 对比处理
            comparisonProcessing(taskId, task, camera);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void comparisonProcessing(Long taskId, ImageProcessingTask task, CameraVo camera) {
        // 原图
        File originalFile = null;
        String localImageUrl = null;
        // 对比图
        File comparisonFile = null;
        String comparisonLocalImageUrl = null;

        try {
            // 原始图片下载到本地，提交算法分析，然后上传MinIo
            if (StringUtils.isBlank(task.getLocalImageUrl())) {

                // 根据url下载图片，并上传至本地MinIo
                originalFile = minioService.downloadToTempFile(task.getOriginalImageUrl());

                MinioStorage storage = minioService.uploadFileNotRemove(
                    InferenceConstant.ORIGINAL_MINIO_KEY,
                    originalFile,
                    "image",
                    task.getCameraId(),
                    originalFile.getName()
                );

                // 获取算法服务器 原始图片url
                localImageUrl = MinioUrlParserUtils.buildUrl(InferenceConstant.ORIGINAL_MINIO_KEY, storage.getBucketName(), storage.getObjectName());
            } else {
                // 读取本地图片
                localImageUrl = task.getLocalImageUrl();
                originalFile = minioService.downloadToTempFile(task.getLocalImageUrl());
            }

            // 对比图片下载到本地，提交算法分析，然后上传MinIo
            if (StringUtils.isBlank(task.getComparisonLocalImageUrl())) {

                // 根据url下载图片，并上传至本地MinIo
                comparisonFile = minioService.downloadToTempFile(task.getComparisonImageUrl());

                MinioStorage storage = minioService.uploadFileNotRemove(
                    InferenceConstant.ORIGINAL_MINIO_KEY,
                    comparisonFile,
                    "comparison_image",
                    task.getCameraId(),
                    comparisonFile.getName()
                );

                // 获取算法服务器 原始图片url
                comparisonLocalImageUrl = MinioUrlParserUtils.buildUrl(InferenceConstant.ORIGINAL_MINIO_KEY, storage.getBucketName(), storage.getObjectName());
            } else {
                // 读取本地图片
                comparisonLocalImageUrl = task.getComparisonLocalImageUrl();
                comparisonFile = minioService.downloadToTempFile(task.getComparisonLocalImageUrl());
            }

            // 更新任务状态，更新本地minio图片地址
            task.setTaskStatus(ImageTaskStatus.PROCESSING);
            task.setLocalImageUrl(localImageUrl);
            task.setComparisonLocalImageUrl(comparisonLocalImageUrl);
            baseMapper.updateById(task);

            // 对比图处理
            algorithmService.processComparisonImage(camera, task, FileUtils.readBytes(originalFile), FileUtils.readBytes(comparisonFile));
        } catch (Exception e) {
            log.error("图片处理失败: taskId={}", taskId, e);
            handleTaskFailure(task, e);
        } finally {
            // 清理临时文件
            FileUtils.del(originalFile);
            FileUtils.del(comparisonFile);
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public void commonProcessing(Long taskId, ImageProcessingTask task, CameraVo camera) {
        File originalFile = null;
        String localImageUrl = null;
        try {
            // 图片下载到本地，提交算法分析，然后上传MinIo
            if (StringUtils.isBlank(task.getLocalImageUrl())) {

                // 解析图片url是否为minio格式
                if (Pattern.compile("^http(s)?://.*192\\.168\\.1\\.124.*").matcher(task.getOriginalImageUrl()).matches()) {// url为124minio
                    // 解析无人机平台MinIO URL
                    MinioUrlParserUtils.MinioUrlInfo urlInfo = MinioUrlParserUtils.parse("uav-minio", task.getOriginalImageUrl());

                    // 下载图片到本地
                    originalFile = minioService.downloadToTempFile(
                        "uav-minio",
                        urlInfo.getBucketName(),
                        urlInfo.getObjectName()
                    );
                } else {
                    // 根据url下载图片，并上传至本地MinIo
                    originalFile = minioService.downloadToTempFile(task.getOriginalImageUrl());
                }
                MinioStorage storage = minioService.uploadFileNotRemove(
                    InferenceConstant.ORIGINAL_MINIO_KEY,
                    originalFile,
                    "image",
                    task.getCameraId(),
                    originalFile.getName()
                );

                // 获取算法服务器 原始图片url
                localImageUrl = MinioUrlParserUtils.buildUrl(InferenceConstant.ORIGINAL_MINIO_KEY, storage.getBucketName(), storage.getObjectName());
            } else {
                // 读取本地图片
                localImageUrl = task.getLocalImageUrl();
                originalFile = minioService.downloadToTempFile(task.getLocalImageUrl());
            }

            // 更新任务状态，更新本地minio图片地址
            task.setTaskStatus(ImageTaskStatus.PROCESSING);
            task.setLocalImageUrl(localImageUrl);
            baseMapper.updateById(task);

            algorithmService.processImage(camera, task, FileUtils.readBytes(originalFile));
        } catch (Exception e) {
            log.error("图片处理失败: taskId={}", taskId, e);
            handleTaskFailure(task, e);
        } finally {
            // 清理临时文件
            FileUtils.del(originalFile);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void retryFailedTasks() {
        Set<String> enableCameraIds = cameraService.getCameraIdsByStatusAndType(CameraStatus.RUNNING, AccessType.IMAGE);
        if (!enableCameraIds.isEmpty()) {
            List<ImageProcessingTask> retryTasks = baseMapper.selectList(Wrappers.<ImageProcessingTask>lambdaQuery()
                .eq(ImageProcessingTask::getTaskStatus, ImageTaskStatus.RETRY)
                .le(ImageProcessingTask::getNextRetryTime, new Date())
                .in(ImageProcessingTask::getCameraId, enableCameraIds)
            );
            for (ImageProcessingTask task : retryTasks) {
                try {
                    processTask(task.getTaskId());
                } catch (Exception e) {
                    log.error("任务重试失败: taskId={}", task.getTaskId(), e);
                }
            }
        }
    }

    @Override
    public ImageProcessingTaskVo getTask(TaskInfoBo bo) {
        Long taskId = Long.valueOf(bo.getTaskId());
        return baseMapper.selectVoOne(Wrappers.<ImageProcessingTask>lambdaQuery().eq(ImageProcessingTask::getTaskId, taskId).eq(ImageProcessingTask::getCameraId, bo.getCameraId()));
    }

    @Override
    public List<ImageProcessingTask> findPendingTasks(List<String> enabledCameraIds, int size) {
        return baseMapper.selectList(Wrappers.<ImageProcessingTask>lambdaQuery()
            .eq(ImageProcessingTask::getTaskStatus, ImageTaskStatus.PENDING)
            .in(ImageProcessingTask::getCameraId, enabledCameraIds)
            .last("limit " + size)
        );
    }

    private void handleTaskFailure(ImageProcessingTask task, Exception e) {
        if (task.getRetryCount() >= maxRetry) {
            task.setTaskStatus(ImageTaskStatus.FAILED);
            task.setErrorMessage("超过最大重试次数: " + e.getMessage());
        } else {
            task.setTaskStatus(ImageTaskStatus.RETRY);
            task.setRetryCount(task.getRetryCount() + 1);
            task.setNextRetryTime(DateUtils.addSeconds(DateUtils.getNowDate(), retryInterval));
            task.setErrorMessage(e.getMessage());
        }
        baseMapper.updateById(task);
    }

    @Override
    public ImageProcessingTask getTaskById(Long taskId) {
        return baseMapper.selectById(taskId);
    }
}

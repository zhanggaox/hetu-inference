package org.dromara.ai.service.impl;

import cn.hutool.core.lang.Assert;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.enumeration.BatchTaskStatus;
import org.dromara.ai.service.IBatchStaticAnalysisService;
import org.dromara.common.oss.constant.InferenceConstant;
import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.domain.MinioStorage;
import org.dromara.ai.domain.bo.CreateImageProcessingBo;
import org.dromara.ai.domain.bo.ImageProcessingBo;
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
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Set;

/**
 * TaskProcessingServiceImpl
 *
 * @author zhanggaoxue
 * @since 2025-08-19  11:12:51
 */
@Slf4j
@Service
public class ImageProcessingTaskServiceImpl implements IImageProcessingTaskService {

    private final ImageProcessingTaskMapper baseMapper;
    private final IMinioService minioService;
    private final ICameraService cameraService;
    private final IAlgorithmService algorithmService;
    private final IBatchStaticAnalysisService batchStaticAnalysisService;

    @Value("${task.max-retry:3}")
    private int maxRetry;

    @Value("${task.retry-interval:30}")
    private int retryInterval;

    @Lazy
    public ImageProcessingTaskServiceImpl(ImageProcessingTaskMapper baseMapper, IMinioService minioService, ICameraService cameraService, IAlgorithmService algorithmService, IBatchStaticAnalysisService batchStaticAnalysisService) {
        this.baseMapper = baseMapper;
        this.minioService = minioService;
        this.cameraService = cameraService;
        this.algorithmService = algorithmService;
        this.batchStaticAnalysisService = batchStaticAnalysisService;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void createTask(CreateImageProcessingBo request) {
        CameraVo camera = cameraService.getCameraById(request.getCameraId());
        Assert.notNull(camera, "摄像头不存在: " + request.getCameraId());
        Assert.notBlank(request.getImageUrl(), "图片URL不能为空");

        ImageProcessingTask task = new ImageProcessingTask();
        task.setCameraId(request.getCameraId());
        task.setOriginalImageUrl(request.getImageUrl());
        task.setTaskStatus(ImageTaskStatus.PENDING);
        task.setImageExt(request.getImageExt());

        task.setBatchTaskItemId(request.getBatchTaskItemId());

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

        if (task.getBatchTaskItemId() != null) {
            // 更新静态任务状态
            batchStaticAnalysisService.updateBatchItemStatus(task.getBatchTaskItemId(),
                task.getTaskStatus().equals(ImageTaskStatus.COMPLETED) ? BatchTaskStatus.COMPLETED : BatchTaskStatus.FAILED);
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
            byte[] originalBytes = FileUtils.readBytes(originalFile);
            byte[] comparisonBytes = FileUtils.readBytes(comparisonFile);

            if (originalBytes == null || originalBytes.length == 0) {
                throw new IllegalStateException("原图内容为空，无法处理: taskId=" + taskId);
            }
            if (comparisonBytes == null || comparisonBytes.length == 0) {
                throw new IllegalStateException("对比图内容为空，无法处理: taskId=" + taskId);
            }

            // 对比任务：由 AlgorithmService 使用帧聚合器推理（以对比图为目标图），并使用 OpenCV+AWT 绘制溯源图
            algorithmService.processComparisonImage(camera, task, originalBytes, comparisonBytes);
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

            // 更新任务状态，更新本地minio图片地址
            task.setTaskStatus(ImageTaskStatus.PROCESSING);
            task.setLocalImageUrl(localImageUrl);
            baseMapper.updateById(task);

            byte[] originalBytes = FileUtils.readBytes(originalFile);

            if (originalBytes == null || originalBytes.length == 0) {
                throw new IllegalStateException("图片内容为空，无法处理: taskId=" + taskId);
            }

            // 统一由 AlgorithmService 使用帧聚合器进行推理，并使用 OpenCV+AWT 绘制溯源图
            int rows = algorithmService.processImage(camera, task, originalBytes);
            
            // 无论是否检测到目标，只要处理成功就标记为完成
            task.setTaskStatus(ImageTaskStatus.COMPLETED);
            baseMapper.updateById(task);
            
            log.info("图片处理完成: taskId={}, detectedObjects={}", taskId, rows);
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
        Set<String> enableCameraIds = cameraService.getCameraIdsByStatusAndType(CameraStatus.RUNNING, Arrays.asList(AccessType.IMAGE, AccessType.MEDIA));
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

    @Override
    public TableDataInfo<ImageProcessingTask> queryPageList(ImageProcessingBo bo, PageQuery pageQuery) {
        LambdaQueryWrapper<ImageProcessingTask> lqw = new LambdaQueryWrapper<>();
        lqw.eq(bo.getTaskId() != null, ImageProcessingTask::getTaskId, bo.getTaskId());
        lqw.eq(bo.getCameraId() != null, ImageProcessingTask::getCameraId, bo.getCameraId());
        lqw.orderByDesc(ImageProcessingTask::getCreateTime);
        Page<ImageProcessingTask> result = baseMapper.selectPage(pageQuery.build(), lqw);
        return TableDataInfo.build(result);
    }
}

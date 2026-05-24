package org.dromara.ai.service.impl;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.io.IoUtil;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.util.IdUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.BatchStaticTask;
import org.dromara.ai.domain.BatchStaticTaskItem;
import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.domain.MinioStorage;
import org.dromara.ai.domain.VideoProcessingTask;
import org.dromara.ai.domain.VideoTaskLog;
import org.dromara.ai.domain.bo.BatchStaticAnalysisBo;
import org.dromara.ai.domain.bo.BatchStaticTaskBo;
import org.dromara.ai.domain.bo.CreateImageProcessingBo;
import org.dromara.ai.domain.bo.CreateVideoFileProcessingBo;
import org.dromara.ai.domain.vo.BatchStaticTaskItemVo;
import org.dromara.ai.domain.vo.BatchStaticTaskVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.enumeration.AccessType;
import org.dromara.ai.enumeration.BatchItemType;
import org.dromara.ai.enumeration.BatchTaskStatus;
import org.dromara.ai.event.StaticAnalysisFinishEvent;
import org.dromara.ai.mapper.BatchStaticTaskItemMapper;
import org.dromara.ai.mapper.BatchStaticTaskMapper;
import org.dromara.ai.mapper.ImageProcessingTaskMapper;
import org.dromara.ai.mapper.VideoProcessingTaskMapper;
import org.dromara.ai.mapper.VideoTaskLogMapper;
import org.dromara.ai.service.IBatchStaticAnalysisService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.IImageProcessingTaskService;
import org.dromara.ai.service.IMinioService;
import org.dromara.ai.service.IVideoProcessingTaskService;
import org.dromara.ai.util.MinioUrlParserUtils;
import org.dromara.common.core.utils.DateUtils;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.oss.constant.InferenceConstant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 批量静态分析服务实现类
 *
 * @author zhanggaoxue
 * @since 2025-03-10
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BatchStaticAnalysisServiceImpl implements IBatchStaticAnalysisService {

    private final BatchStaticTaskMapper batchTaskMapper;
    private final BatchStaticTaskItemMapper batchItemMapper;
    private final ImageProcessingTaskMapper imageProcessingTaskMapper;
    private final VideoTaskLogMapper videoTaskLogMapper;
    private final VideoProcessingTaskMapper videoProcessingTaskMapper;
    private final ICameraService cameraService;
    private final IMinioService minioService;
    private final IImageProcessingTaskService imageTaskService;
    private final IVideoProcessingTaskService videoTaskService;

    @Value("${task.max-retry:3}")
    private int maxRetry;

    @Value("${task.retry-interval:30}")
    private int retryInterval;

    @Value("${public-network.minio}")
    private String publicMinioUrl;

    @Override
    @Async
    @Transactional(rollbackFor = Exception.class)
    public void createBatchTask(BatchStaticAnalysisBo bo) {
        // 创建摄像头
        bo.getCameraBo().setAccessType(AccessType.MEDIA);
        CameraVo camera = cameraService.saveOrUpdateCamera(bo.getCameraBo());

        // 下载 ZIP 文件到临时目录并解压
        Path tempDir = null;
        File zipFile = null;
        try {
            tempDir = Files.createTempDirectory("batch_analysis_");
            zipFile = minioService.downloadToTempFile(bo.getZipFileUrl(), ".zip");

            // 解压 ZIP 文件
            List<FileItemInfo> fileInfoList = decompressZip(camera.getCameraId(), zipFile, tempDir.toString());
            Assert.notEmpty(fileInfoList, "ZIP 压缩包内没有有效的文件");

            // 创建批量任务
            BatchStaticTask batchTask = new BatchStaticTask();
            batchTask.setTaskName(StringUtils.defaultString(bo.getTaskName(), "批量任务_" + IdUtil.fastSimpleUUID()));
            batchTask.setCameraId(camera.getCameraId());
            batchTask.setZipFileUrl(bo.getZipFileUrl());
            batchTask.setFileCount(fileInfoList.size());
            batchTask.setBatchStatus(BatchTaskStatus.PENDING);

            batchTaskMapper.insert(batchTask);

            // 创建子任务项
            List<BatchStaticTaskItem> items = new ArrayList<>();
            for (FileItemInfo fileInfo : fileInfoList) {
                BatchStaticTaskItem item = new BatchStaticTaskItem();
                item.setBatchTaskId(batchTask.getBatchTaskId());
                item.setCameraId(camera.getCameraId());
                item.setFileName(fileInfo.getFileName());
                item.setFileType(fileInfo.getFileType());
                item.setFileUrl(fileInfo.getFilePath());
                item.setItemStatus(BatchTaskStatus.PENDING);
                items.add(item);
            }

            if (!items.isEmpty()) {
                batchItemMapper.insertBatch(items);
            }

        } catch (Exception e) {
            log.error("创建批量任务失败", e);
            throw new RuntimeException("创建批量任务失败：" + e.getMessage());
        } finally {
            if (zipFile != null) {
                try {
                    FileUtil.del(zipFile);
                } catch (Exception e) {
                    log.warn("清理压缩文件失败：{}", zipFile.getAbsolutePath(), e);
                }
            }
            // 清理临时目录
            if (tempDir != null) {
                try {
                    FileUtil.del(tempDir.toFile().getAbsolutePath());
                } catch (Exception e) {
                    log.warn("清理临时目录失败：{}", tempDir, e);
                }
            }
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void processBatchTask(Long batchTaskId) {
        BatchStaticTask batchTask = batchTaskMapper.selectById(batchTaskId);

        if (batchTask == null) {
            log.warn("批量任务不存在：batchTaskId={}", batchTaskId);
            return;
        }

        if (!BatchTaskStatus.isPendingOrProcessing(batchTask.getBatchStatus())) {
            log.warn("批量任务状态不可处理：batchTaskId={}, status={}", batchTaskId, batchTask.getBatchStatus().getName());
            return;
        }

        // 更新任务状态为处理中
        batchTask.setBatchStatus(BatchTaskStatus.PROCESSING);
        batchTaskMapper.updateById(batchTask);

        // 获取所有待处理的子任务
        List<BatchStaticTaskItem> pendingItems = batchItemMapper.selectList(new LambdaQueryWrapper<BatchStaticTaskItem>()
            .eq(BatchStaticTaskItem::getBatchTaskId, batchTaskId)
            .eq(BatchStaticTaskItem::getItemStatus, BatchTaskStatus.PENDING));

        for (BatchStaticTaskItem item : pendingItems) {
            try {
                processBatchItem(item.getItemId());
            } catch (Exception e) {
                log.error("处理批量任务子项失败：itemId={}", item.getItemId(), e);
            }
        }

        // 检查是否所有子任务都已完成
//        checkAndUpdateBatchTaskStatus(batchTaskId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void processBatchItem(Long batchItemId) {
        BatchStaticTaskItem item = batchItemMapper.selectById(batchItemId);
        if (item == null) {
            log.warn("批量任务子项不存在：itemId={}", batchItemId);
            return;
        }

        CameraVo camera = cameraService.getCameraById(item.getCameraId());
        Assert.notNull(camera, "摄像头不存在：" + item.getCameraId());

        try {
            // 更新子任务状态
            item.setItemStatus(BatchTaskStatus.PROCESSING);
            batchItemMapper.updateById(item);

            if (BatchItemType.IMAGE.equals(item.getFileType())) {
                // 图片处理
                processImageItem(item);
            } else if (BatchItemType.VIDEO.equals(item.getFileType())) {
                // 视频处理
                processVideoItem(item);
            }

            // 更新子任务状态为成功
//            item.setItemStatus(BatchTaskStatus.COMPLETED);
            batchItemMapper.updateById(item);

            // 更新父任务进度
//            updateBatchTaskProgress(item.getBatchTaskId());

        } catch (Exception e) {
            log.error("处理批量任务子项失败：itemId={}", batchItemId, e);
            handleItemFailure(item, e);
        }
    }

    /**
     * 处理图片类型子任务
     */
    private void processImageItem(BatchStaticTaskItem item) throws Exception {
        log.info("开始处理图片：fileName={}, cameraId={}", item.getFileName(), item.getCameraId());

        try {
            createImageTask(item);

            log.info("图片处理完成：fileName={}, cameraId={}", item.getFileName(), item.getCameraId());
        } finally {
            // nothing
        }
    }

    /**
     * 处理视频类型子任务
     */
    private void processVideoItem(BatchStaticTaskItem item) throws Exception {
        log.info("开始处理视频：fileName={}, cameraId={}", item.getFileName(), item.getCameraId());

//        // 下载视频到临时文件
//        File videoFile = minioService.downloadToTempFile(item.getFileUrl());
//
//        try {
//            // 使用 JavaCV 抽帧
//            int frameCount = extractFramesFromVideo(videoFile, item, camera);
//            item.setFrameCount(frameCount);
//
//            log.info("视频处理完成：fileName={}, cameraId={}, 总帧数={}", item.getFileName(), item.getCameraId(), frameCount);
//        } finally {
//            FileUtils.del(videoFile);
//        }

        try {
            // 创建视频处理任务
            createVideoTask(item);
        } catch (Exception e) {
            e.printStackTrace();
        }

    }

    /**
     * 创建视频处理任务
     */
    private void createVideoTask(BatchStaticTaskItem item) {

        CreateVideoFileProcessingBo bo = new CreateVideoFileProcessingBo();
        bo.setBatchTaskItemId(item.getItemId());
        bo.setCameraId(item.getCameraId());
        bo.setFileUrl(item.getFileUrl());

        videoTaskService.createVideoFileProcessingTask(bo);
    }

//    /**
//     * 从视频中提取帧并处理
//     */
//    private int extractFramesFromVideo(File videoFile, BatchTaskItem item, CameraVo camera) throws Exception {
//        // 使用 JavaCV 的 FFmpegFrameGrabber 进行抽帧
//        try (FFmpegFrameGrabber grabber = new FFmpegFrameGrabber(videoFile)) {
//            grabber.start();
//            Frame frame;
//            Java2DFrameConverter converter = new Java2DFrameConverter();
//
//            while ((frame = grabber.grabImage()) != null) {
//                if (frame.image == null) continue;
//
//                BufferedImage bufferedImage = converter.getBufferedImage(frame);
//                ByteArrayOutputStream baos = new ByteArrayOutputStream();
//                ImageIO.write(bufferedImage, "jpg", baos);
//                byte[] frameBytes = baos.toByteArray();
//
//                // 处理每一帧 (与图片处理逻辑一致)
//                ImageProcessingTask task = createImageTask(item, null);
//                algorithmService.processVideo();
//            }
//        }
//
//        // 临时实现：返回 0，表示未处理
//        log.warn("视频抽帧功能暂未实现，需要添加 JavaCV 依赖");
//
//        return frameCount;
//    }

    /**
     * 创建图片处理任务
     */
    private void createImageTask(BatchStaticTaskItem item) {
//        ImageProcessingTask task = new ImageProcessingTask();
//        task.setBatchTaskItemId(item.getItemId());
//        task.setCameraId(item.getCameraId());
//        task.setOriginalImageUrl(imageUrl);
//        task.setTaskStatus(ImageTaskStatus.PENDING);

        CreateImageProcessingBo bo = new CreateImageProcessingBo();
        bo.setBatchTaskItemId(item.getItemId());
        bo.setCameraId(item.getCameraId());
        bo.setImageUrl(item.getFileUrl());
        imageTaskService.createTask(bo);
    }

    /**
     * 更新批量任务进度
     */
//    private void updateBatchTaskProgress(Long batchTaskId) {
//        List<BatchStaticTaskItem> items = batchItemMapper.selectList(
//            new LambdaQueryWrapper<BatchStaticTaskItem>().eq(BatchStaticTaskItem::getBatchTaskId, batchTaskId)
//        );
//
//        int successCount = (int) items.stream()
//            .filter(i -> BatchTaskStatus.COMPLETED.equals(i.getItemStatus()))
//            .count();
//        int failedCount = (int) items.stream()
//            .filter(i -> BatchTaskStatus.FAILED.equals(i.getItemStatus()))
//            .count();
//        int processedCount = successCount + failedCount;
//
//        BatchStaticTask batchTask = batchTaskMapper.selectById(batchTaskId);
//        if (batchTask != null) {
//            batchTask.setProcessedCount(processedCount);
//            batchTask.setSuccessCount(successCount);
//            batchTask.setFailedCount(failedCount);
//            batchTaskMapper.updateById(batchTask);
//        }
//    }

    /**
     * 检查并更新批量任务状态
     */
    @Override
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW)
    public void checkAndUpdateBatchTaskStatus(Long batchTaskId) {
        List<BatchStaticTaskItem> items = batchItemMapper.selectList(
            new LambdaQueryWrapper<BatchStaticTaskItem>().eq(BatchStaticTaskItem::getBatchTaskId, batchTaskId)
        );

        boolean allCompleted = items.stream()
            .allMatch(i -> BatchTaskStatus.COMPLETED.equals(i.getItemStatus()) ||
                BatchTaskStatus.FAILED.equals(i.getItemStatus()));

        BatchStaticTask batchTask = batchTaskMapper.selectById(batchTaskId);

        // 成功条目数
        long successCount = items.stream().filter(i -> BatchTaskStatus.COMPLETED.equals(i.getItemStatus())).count();
        batchTask.setSuccessCount((int) successCount);
        // 失败条目数
        long failedCount = items.stream().filter(i -> BatchTaskStatus.FAILED.equals(i.getItemStatus())).count();
        batchTask.setFailedCount((int) failedCount);
        // 处理条目数
        long processedCount = successCount + failedCount;
        batchTask.setProcessedCount((int) processedCount);

        if (allCompleted) {
            boolean hasFailed = items.stream().anyMatch(i -> BatchTaskStatus.FAILED.equals(i.getItemStatus()));
            batchTask.setBatchStatus(hasFailed ? BatchTaskStatus.FAILED : BatchTaskStatus.COMPLETED);
            log.info("批量任务完成：batchTaskId={}, status={}", batchTaskId, batchTask.getBatchStatus());

            // 向下游发送静态分析任务完成通知
            try {
                SpringUtils.context().publishEvent(new StaticAnalysisFinishEvent(batchTask.getCameraId(), batchTaskId));
            } catch (Exception e) {
                // nothing
            }
        }

        batchTaskMapper.updateById(batchTask);
    }

    /**
     * 处理子任务失败
     */
    private void handleItemFailure(BatchStaticTaskItem item, Exception e) {
        Integer retryCount = item.getRetryCount() == null ? 0 : item.getRetryCount();
        if (retryCount >= maxRetry) {
            item.setItemStatus(BatchTaskStatus.FAILED);
            item.setErrorMessage("超过最大重试次数：" + e.getMessage());
        } else {
            item.setItemStatus(BatchTaskStatus.RETRY);
            item.setRetryCount(retryCount + 1);
            item.setNextRetryTime(DateUtils.addSeconds(DateUtils.getNowDate(), retryInterval));
            item.setErrorMessage(e.getMessage());
        }
        batchItemMapper.updateById(item);
//        updateBatchTaskProgress(item.getBatchTaskId());
    }

    @Override
    public void retryFailedBatchTasks() {
        List<BatchStaticTaskItem> retryItems = batchItemMapper.selectList(
            new LambdaQueryWrapper<BatchStaticTaskItem>()
                .eq(BatchStaticTaskItem::getItemStatus, BatchTaskStatus.RETRY)
                .le(BatchStaticTaskItem::getNextRetryTime, new Date())
                .last("limit 20")
        );

        for (BatchStaticTaskItem item : retryItems) {
            try {
                processBatchItem(item.getItemId());
            } catch (Exception e) {
                log.error("批量任务子项重试失败：itemId={}", item.getItemId(), e);
            }
        }
    }

    @Override
    public void updateBatchItemStatus(Long batchItemId, BatchTaskStatus status) {
        batchItemMapper.update(null,
            Wrappers.<BatchStaticTaskItem>lambdaUpdate()
                .eq(BatchStaticTaskItem::getItemId, batchItemId)
                .set(BatchStaticTaskItem::getItemStatus, status));
    }

    /**
     * 解压 ZIP 文件
     */
    private List<FileItemInfo> decompressZip(String cameraId, File zipFile, String destDir) throws IOException {
        List<FileItemInfo> fileInfoList = new ArrayList<>();

        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
            ZipEntry entry;

            while ((entry = zis.getNextEntry()) != null) {
                if (!entry.isDirectory() && isValidFile(entry.getName())) {
                    // todo 添加文件类型判断，非图片或视频的文件直接丢弃

                    File outputFile = new File(destDir, entry.getName());

                    // 使用 try-with-resources 确保 FileOutputStream 被关闭
                    try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                        IoUtil.copy(zis, fos);
                    }

                    FileItemInfo info = new FileItemInfo();
                    info.setFileName(entry.getName());
                    MinioStorage storage = minioService.uploadFile(
                        InferenceConstant.ORIGINAL_MINIO_KEY,
                        outputFile,
                        "batch_org_file",
                        cameraId,
                        outputFile.getName()
                    );

                    // 获取算法服务器 原始图片 url
                    String localImageUrl = MinioUrlParserUtils.buildUrl(InferenceConstant.ORIGINAL_MINIO_KEY, storage.getBucketName(), storage.getObjectName());

                    info.setFilePath(localImageUrl);

                    info.setFileType(determineFileType(entry.getName()));
                    fileInfoList.add(info);
                }
                zis.closeEntry();
            }
        } catch (Exception e) {
            log.error("解压 ZIP 文件时出错：{}", e.getMessage(), e);
            throw new RuntimeException("解压 ZIP 文件失败", e);
        }

        return fileInfoList;
    }

    /**
     * 判断文件是否有效
     */
    private boolean isValidFile(String fileName) {
        String lowerName = fileName.toLowerCase();
        return lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") ||
            lowerName.endsWith(".png") || lowerName.endsWith(".bmp") ||
            lowerName.endsWith(".mp4") || lowerName.endsWith(".avi") ||
            lowerName.endsWith(".mov") || lowerName.endsWith(".mkv");
    }

    /**
     * 确定文件类型
     */
    private BatchItemType determineFileType(String fileName) {
        String lowerName = fileName.toLowerCase();
        if (lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") ||
            lowerName.endsWith(".png") || lowerName.endsWith(".bmp")) {
            return BatchItemType.IMAGE;
        } else if (lowerName.endsWith(".mp4") || lowerName.endsWith(".avi") ||
            lowerName.endsWith(".mov") || lowerName.endsWith(".mkv")) {
            return BatchItemType.VIDEO;
        }
        throw new IllegalArgumentException("不支持的文件类型：" + fileName);
    }

    /**
     * 文件信息类
     */
    private static class FileItemInfo {
        private String fileName;
        private String filePath;
        private BatchItemType fileType;

        public String getFileName() {
            return fileName;
        }

        public void setFileName(String fileName) {
            this.fileName = fileName;
        }

        public String getFilePath() {
            return filePath;
        }

        public void setFilePath(String filePath) {
            this.filePath = filePath;
        }

        public BatchItemType getFileType() {
            return fileType;
        }

        public void setFileType(BatchItemType fileType) {
            this.fileType = fileType;
        }
    }

    @Override
    public TableDataInfo<BatchStaticTaskVo> queryPageList(BatchStaticTaskBo bo, PageQuery pageQuery) {
        // 构建查询条件
        LambdaQueryWrapper<BatchStaticTask> wrapper = Wrappers.lambdaQuery();

        // 任务名称模糊查询
        if (StringUtils.isNotBlank(bo.getTaskName())) {
            wrapper.like(BatchStaticTask::getTaskName, bo.getTaskName());
        }

        // 摄像头ID精确查询
        if (StringUtils.isNotBlank(bo.getCameraId())) {
            wrapper.eq(BatchStaticTask::getCameraId, bo.getCameraId());
        }

        // 状态查询
        if (bo.getBatchStatus() != null) {
            wrapper.eq(BatchStaticTask::getBatchStatus, bo.getBatchStatus());
        }

        // 时间范围查询
        if (StringUtils.isNotBlank(bo.getStartTime())) {
            wrapper.ge(BatchStaticTask::getCreateTime, bo.getStartTime());
        }
        if (StringUtils.isNotBlank(bo.getEndTime())) {
            wrapper.le(BatchStaticTask::getCreateTime, bo.getEndTime());
        }

        // 按创建时间倒序
        wrapper.orderByDesc(BatchStaticTask::getCreateTime);

        // 分页查询
        var page = batchTaskMapper.selectPage(pageQuery.build(), wrapper);

        // 转换为 VO
        List<BatchStaticTaskVo> voList = page.getRecords().stream()
            .map(this::convertToVo)
            .collect(Collectors.toList());

        // 构建返回结果（使用构造函数自动设置 code=200 和 msg="查询成功"）
        return new TableDataInfo<>(voList, page.getTotal());
    }

    @Override
    public BatchStaticTaskVo queryById(Long batchTaskId) {
        BatchStaticTask task = batchTaskMapper.selectById(batchTaskId);
        if (task == null) {
            return null;
        }
        return convertToVo(task);
    }

    @Override
    public List<BatchStaticTaskItemVo> queryItemList(Long batchTaskId) {
        // 查询任务是否存在
        BatchStaticTask task = batchTaskMapper.selectById(batchTaskId);
        if (task == null) {
            throw new RuntimeException("批量任务不存在：" + batchTaskId);
        }

        // 查询所有子项
        List<BatchStaticTaskItem> items = batchItemMapper.selectList(
            Wrappers.<BatchStaticTaskItem>lambdaQuery()
                .eq(BatchStaticTaskItem::getBatchTaskId, batchTaskId)
                .orderByAsc(BatchStaticTaskItem::getCreateTime)
        );

        // 转换为 VO 并填充处理结果图片
        return items.stream()
            .map(item -> convertToItemVoWithResults(item, batchTaskId))
            .collect(Collectors.toList());
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Boolean deleteById(Long batchTaskId) {
        // 查询任务是否存在
        BatchStaticTask task = batchTaskMapper.selectById(batchTaskId);
        if (task == null) {
            throw new RuntimeException("批量任务不存在：" + batchTaskId);
        }

        // 如果任务正在处理中，不允许删除
        if (BatchTaskStatus.PROCESSING.equals(task.getBatchStatus())) {
            throw new RuntimeException("任务正在处理中，无法删除");
        }

        // 删除所有子项
        batchItemMapper.delete(
            Wrappers.<BatchStaticTaskItem>lambdaQuery()
                .eq(BatchStaticTaskItem::getBatchTaskId, batchTaskId)
        );

        // 删除主任务
        int result = batchTaskMapper.deleteById(batchTaskId);

        return result > 0;
    }

    /**
     * 转换为 VO
     */
    private BatchStaticTaskVo convertToVo(BatchStaticTask task) {
        BatchStaticTaskVo vo = new BatchStaticTaskVo();
        vo.setBatchTaskId(task.getBatchTaskId());
        vo.setTaskName(task.getTaskName());
        vo.setCameraId(task.getCameraId());
        vo.setZipFileUrl(task.getZipFileUrl());
        vo.setFileCount(task.getFileCount());
        vo.setProcessedCount(task.getProcessedCount());
        vo.setSuccessCount(task.getSuccessCount());
        vo.setFailedCount(task.getFailedCount());
        vo.setBatchStatus(task.getBatchStatus());
        vo.setErrorMessage(task.getErrorMessage());
        vo.setCreateTime(task.getCreateTime());
        vo.setUpdateTime(task.getUpdateTime());

        // 计算进度百分比
        if (task.getFileCount() != null && task.getFileCount() > 0) {
            double progress = (double) task.getProcessedCount() / task.getFileCount() * 100;
            vo.setProgressPercent(Math.round(progress * 100.0) / 100.0);
        } else {
            vo.setProgressPercent(0.0);
        }

        return vo;
    }

    /**
     * 转换子项为 VO
     */
    private BatchStaticTaskItemVo convertToItemVo(BatchStaticTaskItem item) {
        BatchStaticTaskItemVo vo = new BatchStaticTaskItemVo();
        vo.setItemId(item.getItemId());
        vo.setBatchTaskId(item.getBatchTaskId());
        vo.setCameraId(item.getCameraId());
        vo.setFileName(item.getFileName());
        vo.setFileType(item.getFileType());
        vo.setFileUrl(item.getFileUrl());
        vo.setItemStatus(item.getItemStatus());
        vo.setErrorMessage(item.getErrorMessage());
        vo.setRetryCount(item.getRetryCount());
        vo.setNextRetryTime(item.getNextRetryTime());
        vo.setCreateTime(item.getCreateTime());
        vo.setUpdateTime(item.getUpdateTime());
        return vo;
    }

    /**
     * 转换子项为 VO 并填充处理结果图片
     */
    private BatchStaticTaskItemVo convertToItemVoWithResults(BatchStaticTaskItem item, Long batchTaskId) {
        BatchStaticTaskItemVo vo = convertToItemVo(item);

        // 根据文件类型查询处理结果
        if (BatchItemType.IMAGE.equals(item.getFileType())) {
            // 图片类型：查询 ai_image_processing_task 表
            ImageProcessingTask imageTask = imageProcessingTaskMapper.selectOne(
                Wrappers.<ImageProcessingTask>lambdaQuery()
                    .eq(ImageProcessingTask::getBatchTaskItemId, item.getItemId())
                    .last("LIMIT 1")
            );
            if (imageTask != null) {
                // 转换原图URL为公网地址
                vo.setFileUrl(convertToPublicUrl(imageTask.getOriginalImageUrl()));
                // 转换结果图URL为公网地址
                vo.setProcessedImageUrl(convertToPublicUrl(imageTask.getProcessedImageUrl()));
            }
        } else if (BatchItemType.VIDEO.equals(item.getFileType())) {
            // 视频类型：先查询 ai_video_task_log，再关联 ai_video_processing_task
            // 1. 根据 batchTaskItemId 查询 video_task_log 获取 vTaskId
            VideoTaskLog videoLog = videoTaskLogMapper.selectOne(
                Wrappers.<VideoTaskLog>lambdaQuery()
                    .eq(VideoTaskLog::getBatchTaskItemId, item.getItemId())
                    .orderByDesc(VideoTaskLog::getLogTime)
                    .last("LIMIT 1")
            );

            if (videoLog != null && videoLog.getVTaskId() != null) {
                // 2. 根据 vTaskId 查询 ai_video_processing_task
                VideoProcessingTask videoTask = videoProcessingTaskMapper.selectById(videoLog.getVTaskId());
                if (videoTask != null) {
                    // 3. 查询该视频任务的所有处理结果图（从 video_task_log 表）
                    List<VideoTaskLog> allLogs = videoTaskLogMapper.selectList(
                        Wrappers.<VideoTaskLog>lambdaQuery()
                            .eq(VideoTaskLog::getVTaskId, videoTask.getVTaskId())
                            .isNotNull(VideoTaskLog::getProcessedImageUrl)
                            .orderByAsc(VideoTaskLog::getLogTime)
                    );

                    // 提取所有 processedImageUrl 并转换为公网地址
                    List<String> resultImages = allLogs.stream()
                        .map(VideoTaskLog::getProcessedImageUrl)
                        .filter(StringUtils::isNotBlank)
                        .map(this::convertToPublicUrl)
                        .collect(Collectors.toList());

                    vo.setVideoResultImages(resultImages);

                    // 如果有结果图，设置第一张为 processedImageUrl（兼容前端）
                    if (!resultImages.isEmpty()) {
                        vo.setProcessedImageUrl(resultImages.get(0));
                    }
                }
            }
        }

        return vo;
    }

    /**
     * 将内网 MinIO URL 转换为公网 URL
     * 例如：http://192.168.1.223:9000/bucket/object -> http://public-domain.com/bucket/object
     *
     * @param originalUrl 原始URL（可能为null）
     * @return 转换后的公网URL，如果原URL为null则返回null
     */
    private String convertToPublicUrl(String originalUrl) {
        if (StringUtils.isBlank(originalUrl)) {
            return null;
        }

        // 如果配置了公网MinIO地址，则进行替换
        if (StringUtils.isNotBlank(publicMinioUrl)) {
            // 提取原始URL的协议（http或https）
            String protocol = "";
            if (originalUrl.startsWith("https://")) {
                protocol = "https://";
            } else if (originalUrl.startsWith("http://")) {
                protocol = "http://";
            }
            
            // 移除公网地址中的协议部分（如果有的话）
            String publicHost = publicMinioUrl;
            if (publicHost.startsWith("https://")) {
                publicHost = publicHost.substring(8);
            } else if (publicHost.startsWith("http://")) {
                publicHost = publicHost.substring(7);
            }
            
            // 只替换域名和端口部分，保留原始协议
            // 匹配模式：协议后面的所有字符直到第一个斜杠之前
            String publicUrl = originalUrl.replaceFirst("(?<=://)[^/]+", publicHost);
            log.debug("URL转换: {} -> {}", originalUrl, publicUrl);
            return publicUrl;
        }

        // 如果没有配置公网地址，返回原URL
        return originalUrl;
    }

    @Override
    public void createBatchTask(MultipartFile zipFile, BatchStaticAnalysisBo bo) {
        // 创建摄像头
        bo.getCameraBo().setAccessType(AccessType.MEDIA);
        CameraVo camera = cameraService.saveOrUpdateCamera(bo.getCameraBo());

        // 将 MultipartFile 转为 File
        File file = null;
        Path tempDir = null;

        try {
            // 创建临时文件
            String originalFilename = zipFile.getOriginalFilename();
            String suffix = originalFilename != null && originalFilename.contains(".")
                ? originalFilename.substring(originalFilename.lastIndexOf("."))
                : ".zip";

            file = File.createTempFile("batch_upload_", suffix);
            zipFile.transferTo(file);  // 关键：将上传文件转移到临时文件

            tempDir = Files.createTempDirectory("batch_analysis_");

            // 解压 ZIP 文件
            List<FileItemInfo> fileInfoList = decompressZip(camera.getCameraId(), file, tempDir.toString());
            Assert.notEmpty(fileInfoList, "ZIP 压缩包内没有有效的文件");

            // 创建批量任务
            BatchStaticTask batchTask = new BatchStaticTask();
            batchTask.setTaskName(StringUtils.defaultString(bo.getTaskName(), "批量任务_" + IdUtil.fastSimpleUUID()));
            batchTask.setCameraId(camera.getCameraId());
            batchTask.setZipFileUrl(bo.getZipFileUrl());
            batchTask.setFileCount(fileInfoList.size());
            batchTask.setBatchStatus(BatchTaskStatus.PENDING);

            batchTaskMapper.insert(batchTask);

            // 创建子任务项
            List<BatchStaticTaskItem> items = new ArrayList<>();
            for (FileItemInfo fileInfo : fileInfoList) {
                BatchStaticTaskItem item = new BatchStaticTaskItem();
                item.setBatchTaskId(batchTask.getBatchTaskId());
                item.setCameraId(camera.getCameraId());
                item.setFileName(fileInfo.getFileName());
                item.setFileType(fileInfo.getFileType());
                item.setFileUrl(fileInfo.getFilePath());
                item.setItemStatus(BatchTaskStatus.PENDING);
                items.add(item);
            }

            if (!items.isEmpty()) {
                batchItemMapper.insertBatch(items);
            }

        } catch (Exception e) {
            log.error("创建批量任务失败", e);
            throw new RuntimeException("创建批量任务失败：" + e.getMessage());
        } finally {
            // 清理临时文件
            if (file != null && file.exists()) {
                try {
                    FileUtil.del(file);
                } catch (Exception e) {
                    log.warn("清理临时文件失败：{}", file.getAbsolutePath(), e);
                }
            }
            // 清理临时目录
            if (tempDir != null) {
                try {
                    FileUtil.del(tempDir.toFile().getAbsolutePath());
                } catch (Exception e) {
                    log.warn("清理临时目录失败：{}", tempDir, e);
                }
            }
        }
    }
}

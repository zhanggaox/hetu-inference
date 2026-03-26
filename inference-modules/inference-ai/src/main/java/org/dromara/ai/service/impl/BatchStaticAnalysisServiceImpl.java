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
import org.dromara.ai.domain.MinioStorage;
import org.dromara.ai.domain.bo.BatchStaticAnalysisBo;
import org.dromara.ai.domain.bo.CreateImageProcessingBo;
import org.dromara.ai.domain.bo.CreateVideoFileProcessingBo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.enumeration.AccessType;
import org.dromara.ai.enumeration.BatchItemType;
import org.dromara.ai.enumeration.BatchTaskStatus;
import org.dromara.ai.event.StaticAnalysisFinishEvent;
import org.dromara.ai.mapper.BatchStaticTaskItemMapper;
import org.dromara.ai.mapper.BatchStaticTaskMapper;
import org.dromara.ai.service.IBatchStaticAnalysisService;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.IImageProcessingTaskService;
import org.dromara.ai.service.IMinioService;
import org.dromara.ai.service.IVideoProcessingTaskService;
import org.dromara.ai.util.MinioUrlParserUtils;
import org.dromara.common.core.utils.DateUtils;
import org.dromara.common.core.utils.SpringUtils;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.oss.constant.InferenceConstant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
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
    private final ICameraService cameraService;
    private final IMinioService minioService;
    private final IImageProcessingTaskService imageTaskService;
    private final IVideoProcessingTaskService videoTaskService;

    @Value("${task.max-retry:3}")
    private int maxRetry;

    @Value("${task.retry-interval:30}")
    private int retryInterval;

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
            SpringUtils.context().publishEvent(new StaticAnalysisFinishEvent(batchTask.getCameraId(), batchTaskId));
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
}

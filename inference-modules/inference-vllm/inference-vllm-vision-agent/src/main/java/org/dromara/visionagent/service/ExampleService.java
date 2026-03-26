package org.dromara.visionagent.service;

import com.ai_service.v1.DetectRequest;
import com.ai_service.v1.DetectResponse;
import com.ai_service.v1.Detection;
import com.ai_service.v1.ErrorDetail;
import com.ai_service.v1.ImageDetections;
import com.ai_service.v1.ImageInput;
import com.ai_service.v1.Label;
import com.ai_service.v1.VisionAgentServiceGrpc;
import com.google.protobuf.ByteString;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bytedeco.opencv.global.opencv_imgproc;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.Point;
import org.bytedeco.opencv.opencv_core.Scalar;
import org.bytedeco.opencv.opencv_core.Size;
import org.dromara.common.core.service.OssService;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.oss.constant.InferenceConstant;
import org.dromara.system.service.ISysOssService;
import org.dromara.system.util.Base64ImageToOssUtils;
import org.dromara.visionagent.domain.VllmDetectTask;
import org.dromara.visionagent.domain.VllmDetectTaskLine;
import org.dromara.visionagent.domain.bo.BatchUrlDetectBo;
import org.dromara.visionagent.domain.bo.DetectBo;
import org.dromara.visionagent.domain.bo.TaskQueryBo;
import org.dromara.visionagent.domain.vo.VllmDetectTaskDetailVo;
import org.dromara.visionagent.domain.vo.VllmDetectTaskLineVo;
import org.dromara.visionagent.domain.vo.VllmDetectTaskVo;
import org.dromara.visionagent.enumeration.VllmDetectCallerType;
import org.dromara.visionagent.enumeration.VllmDetectTaskSource;
import org.dromara.visionagent.enumeration.VllmDetectTaskStatus;
import org.dromara.visionagent.enumeration.VllmDetectType;
import org.dromara.visionagent.mapper.VllmDetectTaskLineMapper;
import org.dromara.visionagent.mapper.VllmDetectTaskMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.bytedeco.opencv.global.opencv_imgcodecs.imread;
import static org.bytedeco.opencv.global.opencv_imgcodecs.imwrite;
import static org.bytedeco.opencv.global.opencv_imgproc.LINE_8;
import static org.bytedeco.opencv.global.opencv_imgproc.rectangle;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * ExampleService
 *
 * @author zhanggaoxue
 * @since 2026-02-26  14:13:01
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ExampleService {

    private final VisionAgentServiceGrpc.VisionAgentServiceBlockingStub visionAgentServiceBlockingStub;
    private final VllmDetectTaskMapper vllmDetectTaskMapper;
    private final VllmDetectTaskLineMapper vllmDetectTaskLineMapper;
    private final OssService ossService;

    @Value("${oss.temp-dir:/home/hetu/inference/service/hetu-inference/image-temp-dir}")
    private String tempDir;

    private final ConcurrentHashMap<Long, SseEmitter> progressEmitters = new ConcurrentHashMap<>();

    public SseEmitter subscribeProgress(Long taskId) {
        SseEmitter emitter = new SseEmitter(3600_000L); // 1 hour timeout
        progressEmitters.put(taskId, emitter);

        emitter.onCompletion(() -> progressEmitters.remove(taskId));
        emitter.onTimeout(() -> progressEmitters.remove(taskId));
        emitter.onError((e) -> progressEmitters.remove(taskId));

        try {
            // 发送连接成功事件，防止某些代理(如Vite)因为长时间没有数据而掐断连接
            emitter.send(SseEmitter.event().name("connect").data("connected"));
        } catch (IOException e) {
            log.error("Failed to send connect event", e);
            progressEmitters.remove(taskId);
        }

        return emitter;
    }

    public Long detect(MultipartFile file, DetectBo bo) {

        VllmDetectTask detectTask = new VllmDetectTask();
        // 临时自动生成uuid
        detectTask.setBusinessId(UUID.randomUUID().toString());
        detectTask.setPrompt(bo.getPrompt());
        detectTask.setDetectType(VllmDetectType.IMAGE);
        detectTask.setTaskStatus(VllmDetectTaskStatus.WAIT);
        detectTask.setCallbackUrl(bo.getCallbackUrl());
        detectTask.setCallerType(VllmDetectCallerType.PLATFORM);
        detectTask.setTaskSource(VllmDetectTaskSource.MANUAL);
        detectTask.setExt1(bo.getExt1());
        detectTask.setExt2(bo.getExt2());

        vllmDetectTaskMapper.insert(detectTask);
        final Long taskId = detectTask.getTaskId();

        checkAndCreateTempDir();
        File tempZipFile = null;
        try {
            tempZipFile = File.createTempFile("upload-", ".zip", new File(tempDir));
            file.transferTo(tempZipFile);
        } catch (IOException e) {
            log.error("Failed to save uploaded zip file", e);
            throw new RuntimeException("文件上传保存失败", e);
        }

        final File savedZipFile = tempZipFile;

        CompletableFuture.runAsync(() -> {
            try {
                processZipFile(taskId, savedZipFile, bo);
            } catch (Exception e) {
                log.error("异步处理批量图片失败", e);
                VllmDetectTask taskToUpdate = vllmDetectTaskMapper.selectById(taskId);
                if (taskToUpdate != null) {
                    taskToUpdate.setTaskStatus(VllmDetectTaskStatus.ERROR);
                    vllmDetectTaskMapper.updateById(taskToUpdate);
                }
                sendProgress(taskId, "{\"status\": \"ERROR\", \"message\": \"" + e.getMessage() + "\"}");
            } finally {
                if (savedZipFile.exists()) {
                    savedZipFile.delete();
                }
            }
        });

        return taskId;
    }

    private void processZipFile(Long taskId, File zipFile, DetectBo bo) throws Exception {
        VllmDetectTask detectTask = vllmDetectTaskMapper.selectById(taskId);
        if (detectTask != null) {
            detectTask.setTaskStatus(VllmDetectTaskStatus.RUNNING);
            vllmDetectTaskMapper.updateById(detectTask);
        }

        int processedCount = 0;

        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(zipFile.toPath()))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }

                String fileName = entry.getName();
                String lowerName = fileName.toLowerCase();
                if (!lowerName.endsWith(".jpg") && !lowerName.endsWith(".jpeg") &&
                    !lowerName.endsWith(".png") && !lowerName.endsWith(".webp") && !lowerName.endsWith(".bmp")) {
                    continue;
                }

                processSingleImage(taskId, entry, zis, bo);

                processedCount++;
                sendProgress(taskId, String.format("{\"processed\": %d, \"fileName\": \"%s\", \"status\": \"PROCESSING\"}", processedCount, fileName.replace("\"", "\\\"")));
            }
        }

        if (detectTask != null) {
            detectTask.setTaskStatus(VllmDetectTaskStatus.COMPLETED);
            vllmDetectTaskMapper.updateById(detectTask);
        }

        sendProgress(taskId, String.format("{\"processed\": %d, \"status\": \"COMPLETED\"}", processedCount));
    }

    private void processSingleImage(Long taskId, ZipEntry entry, ZipInputStream zis, DetectBo bo) throws Exception {
        VllmDetectTaskLine detectTaskLine = new VllmDetectTaskLine();
        detectTaskLine.setTaskId(taskId);
        detectTaskLine.setOriginalImageUrl(entry.getName());
        vllmDetectTaskLineMapper.insert(detectTaskLine);

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int len;
        while ((len = zis.read(buffer)) > 0) {
            baos.write(buffer, 0, len);
        }
        byte[] imageData = baos.toByteArray();

        ImageInput imageInput = ImageInput.newBuilder()
                .setImageId(String.valueOf(detectTaskLine.getTaskLineId()))
                .setData(ByteString.copyFrom(imageData))
                .setMimeType("image/jpeg")
                .build();

        List<ImageInput> images = new ArrayList<>();
        images.add(imageInput);

        DetectRequest request = DetectRequest.newBuilder()
                .setPromptA(bo.getPrompt())
                .addAllImages(images)
                .build();

//        log.info("发送gRPC请求到VisionAgentService: {}", request);
        log.info("发送gRPC请求");
        DetectResponse response = visionAgentServiceBlockingStub.detect(request);
        log.info("收到gRPC响应: {}", response);
//        log.info("收到gRPC响应");

        File tempImageFile = new File(tempDir, "temp_" + System.currentTimeMillis() + "_" + entry.getName().replaceAll("[\\\\/:*?\"<>|]", "_"));
        Files.write(tempImageFile.toPath(), imageData);

        String renderedImagePath = processDetectionResults(response, tempImageFile, detectTaskLine);

        if (renderedImagePath != null) {
            File renderedImageFile = new File(renderedImagePath);
            byte[] renderedBytes = Files.readAllBytes(renderedImageFile.toPath());
            String imageBase64 = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(renderedBytes);

            Long ossId = Base64ImageToOssUtils.uploadBase64ImageToOss(InferenceConstant.PROCESSED_MINIO_KEY, imageBase64);
            detectTaskLine.setProcessedImageOssId(ossId);

            renderedImageFile.delete();
        }

        tempImageFile.delete();
        vllmDetectTaskLineMapper.updateById(detectTaskLine);
    }

    private void sendProgress(Long taskId, String message) {
        SseEmitter emitter = progressEmitters.get(taskId);
        if (emitter != null) {
            try {
                emitter.send(message);
            } catch (IOException e) {
                log.error("Failed to send SSE progress for taskId {}", taskId, e);
                progressEmitters.remove(taskId);
            }
        }
    }

    public File downloadToTempFile(String imageUrl) {
        // 创建URL，根据imageurl下载图片存到本地tempDir路径下，返回下载后文件的全路径
        try {
            // 创建URL对象
            java.net.URL url = new java.net.URL(imageUrl);

            // 打开连接
            java.net.HttpURLConnection connection = (java.net.HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);

            // 获取输入流
            java.io.InputStream inputStream = connection.getInputStream();

            checkAndCreateTempDir();

            // 创建临时文件
            File tempFile = File.createTempFile("image-", ".jpg", new File(tempDir));

            // 将输入流写入文件
            try (java.io.FileOutputStream outputStream = new java.io.FileOutputStream(tempFile)) {
                byte[] buffer = new byte[4096];
                int bytesRead;
                while ((bytesRead = inputStream.read(buffer)) != -1) {
                    outputStream.write(buffer, 0, bytesRead);
                }
            }

            // 关闭流
            inputStream.close();
            connection.disconnect();

            // 返回文件
            return tempFile;
        } catch (Exception e) {
            throw new RuntimeException("图片下载失败: " + e.getMessage(), e);
        }
    }

    /**
     * 检查并创建临时目录
     */
    private void checkAndCreateTempDir() {
        if (StringUtils.isNotEmpty(tempDir)) {
            File dir = new File(tempDir);
            if (!dir.exists()) {
                boolean created = dir.mkdirs();
                if (created) {
                    log.info("成功创建临时目录: {}", tempDir);
                } else {
                    log.error("创建临时目录失败: {}", tempDir);
                }
            }
        }
    }

    public List<String> getTaskResults(Long taskId) {
        List<VllmDetectTaskLine> lines = vllmDetectTaskLineMapper.selectList(
            new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<VllmDetectTaskLine>()
                .eq(VllmDetectTaskLine::getTaskId, taskId)
        );

        List<String> resultUrls = new ArrayList<>();
        for (VllmDetectTaskLine line : lines) {
            if (line.getProcessedImageOssId() != null) {
                String url = ossService.selectUrlByIds(String.valueOf(line.getProcessedImageOssId()));
                if (StringUtils.isNotEmpty(url)) {
                    resultUrls.add(url);
                }
            }
        }
        return resultUrls;
    }

    /**
     * 处理检测结果并绘制检测框
     * 参照test_client.py的实现逻辑
     *
     * @param response          gRPC响应
     * @param originalImageFile 原始图片文件
     * @param taskLine          任务明细
     * @return 渲染后的图片路径，如果未绘制则返回null
     */
    private String processDetectionResults(DetectResponse response, File originalImageFile, VllmDetectTaskLine taskLine) {
        try {
            // 如果服务端返回了renderedImages，则优先使用服务端的结果
            if (response.getRenderedImagesCount() > 0) {
                log.info("服务端已返回渲染图片，共 {} 张", response.getRenderedImagesCount());
                // 这里可以保存服务端返回的渲染图片
//                return saveServerRenderedImages(response, taskLine);
            }

            // 如果服务端没有返回renderedImages，则在本地使用OpenCV绘制
            if (response.getResultsCount() > 0) {
                log.info("服务端未返回渲染图片，将在本地绘制检测框");
                return drawDetectionsWithOpenCV(response, originalImageFile, taskLine);
            }

            log.info("无检测结果，无需绘制");
            return null;

        } catch (Exception e) {
            log.error("处理检测结果失败", e);
            return null;
        }
    }

    /**
     * 保存服务端返回的渲染图片
     */
    private String saveServerRenderedImages(DetectResponse response, VllmDetectTaskLine taskLine) {
        try {
            for (int i = 0; i < response.getRenderedImagesCount(); i++) {
                com.ai_service.v1.RenderedImageRef renderedImage = response.getRenderedImages(i);

                // renderedImage使用oneof，要么是data要么是uri
                if (renderedImage.hasData() && renderedImage.getData().size() > 0) {
                    byte[] imageData = renderedImage.getData().toByteArray();
                    String mimeType = renderedImage.getMimeType();
                    String imageId = renderedImage.getImageId();

                    // 确定文件扩展名
                    String ext = "jpg";
                    if (mimeType != null) {
                        if (mimeType.toLowerCase().contains("png")) {
                            ext = "png";
                        } else if (mimeType.toLowerCase().contains("webp")) {
                            ext = "webp";
                        }
                    }

                    // 生成安全的文件名
                    String safeImageId = (imageId != null ? imageId : "rendered")
                        .replace("/", "_").replace("\\", "_");

                    String fileName = String.format("%s_%d.%s", safeImageId, i, ext);
                    File outputFile = new File(tempDir, fileName);

                    // 保存文件
                    Files.write(outputFile.toPath(), imageData);
                    log.info("保存服务端渲染图片: {}", outputFile.getAbsolutePath());

                    // 返回第一张图片的路径
                    if (i == 0) {
                        return outputFile.getAbsolutePath();
                    }
                } else if (renderedImage.hasUri() && !renderedImage.getUri().isEmpty()) {
                    log.info("渲染图片为URI格式: {}", renderedImage.getUri());
                    // 如果是URI格式，这里可以实现下载逻辑
                }
            }
        } catch (Exception e) {
            log.error("保存服务端渲染图片失败", e);
        }
        return null;
    }

    /**
     * 使用OpenCV在本地绘制检测框
     */
    private String drawDetectionsWithOpenCV(DetectResponse response, File originalImageFile, VllmDetectTaskLine taskLine) {
        Mat image = null;
        try {
            // 读取原始图片
            image = imread(originalImageFile.getAbsolutePath());
            if (image.empty()) {
                log.error("无法读取原始图片: {}", originalImageFile.getAbsolutePath());
                return null;
            }

            log.info("原始图片尺寸: {} x {}", image.cols(), image.rows());

            // 遍历每张图片的检测结果
            for (int i = 0; i < response.getResultsCount(); i++) {
                com.ai_service.v1.ImageDetections imageDetection = response.getResults(i);
                String imageId = imageDetection.getImageId();

                log.info("处理图片ID: {}, 检测框数量: {}", imageId, imageDetection.getDetectionsCount());

                // 绘制每个检测框
                for (int j = 0; j < imageDetection.getDetectionsCount(); j++) {
                    com.ai_service.v1.Detection detection = imageDetection.getDetections(j);
                    com.ai_service.v1.BoundingBox box = detection.getBox();

                    // 获取坐标
                    int x1 = Math.round(box.getX1());
                    int y1 = Math.round(box.getY1());
                    int x2 = Math.round(box.getX2());
                    int y2 = Math.round(box.getY2());

                    // 确保坐标在图片范围内
                    x1 = Math.max(0, Math.min(x1, image.cols() - 1));
                    y1 = Math.max(0, Math.min(y1, image.rows() - 1));
                    x2 = Math.max(0, Math.min(x2, image.cols() - 1));
                    y2 = Math.max(0, Math.min(y2, image.rows() - 1));

                    // 绘制矩形框（红色，线宽2）
                    rectangle(image,
                        new Point(x1, y1),
                        new Point(x2, y2),
                        new Scalar(0, 0, 255, 0), // BGR格式：红色
                        2,
                        LINE_8,
                        0);

                    // 构建标签文本
                    StringBuilder labelBuilder = new StringBuilder();
                    for (int k = 0; k < detection.getLabelsCount(); k++) {
                        com.ai_service.v1.Label label = detection.getLabels(k);
                        if (k > 0) labelBuilder.append(",");
                        labelBuilder.append(label.getName());
                    }
                    String labelTxt = labelBuilder.toString();

                    // 绘制标签文本（如果有的话）
                    if (!labelTxt.isEmpty()) {
                        int[] baseLine = new int[1];
                        Size labelSize = opencv_imgproc.getTextSize(labelTxt, opencv_imgproc.FONT_HERSHEY_SIMPLEX,
                            0.72, 1, baseLine);  // 缩放20%：字体大小从0.9变为0.72，粗细从2变为1

                        int labelY = Math.max(y1, labelSize.height());
                        org.bytedeco.opencv.opencv_core.Point labelPt = new org.bytedeco.opencv.opencv_core.Point(x1, labelY);

                        opencv_imgproc.rectangle(image,
                            new org.bytedeco.opencv.opencv_core.Point(x1, labelY - labelSize.height() - 4),  // 调整背景矩形高度
                            new org.bytedeco.opencv.opencv_core.Point(x1 + labelSize.width(), labelY + baseLine[0]),
                            new Scalar(0, 0, 255, 0), -1, opencv_imgproc.LINE_AA, 0);

                        opencv_imgproc.putText(image, labelTxt, labelPt, opencv_imgproc.FONT_HERSHEY_SIMPLEX,
                            0.72, new Scalar(255, 255, 255, 0), 1, opencv_imgproc.LINE_AA, false);  // 缩放20%：字体大小从0.9变为0.72，粗细从2变为1
                    }

                    log.debug("绘制检测框: [{}, {}, {}, {}], 标签: {}, 置信度: {}",
                        x1, y1, x2, y2, labelTxt, detection.getScore());
                }
            }

            // 保存绘制后的图片
            String baseName = originalImageFile.getName();
            int dotIndex = baseName.lastIndexOf('.');
            if (dotIndex > 0) {
                baseName = baseName.substring(0, dotIndex);
            }
            String outputFileName = String.format("%s_vis.jpg", baseName);
            File outputFile = new File(tempDir, outputFileName);

            boolean success = imwrite(outputFile.getAbsolutePath(), image);
            if (success) {
                log.info("保存本地绘制的可视化图片: {}", outputFile.getAbsolutePath());
                return outputFile.getAbsolutePath();
            } else {
                log.error("保存可视化图片失败");
                return null;
            }

        } catch (Exception e) {
            log.error("使用OpenCV绘制检测框失败", e);
            return null;
        } finally {
            // 释放资源
            if (image != null) {
                image.release();
            }
        }
    }

    // ======================== 需求1：批量URL图片检测 ========================

    /**
     * 批量URL图片检测（供外部平台调用）
     */
    public Long batchUrlDetect(BatchUrlDetectBo bo) {
        if (bo.getImageUrls() == null || bo.getImageUrls().isEmpty()) {
            throw new RuntimeException("imageUrls不能为空");
        }

        // 1. 创建主任务
        VllmDetectTask detectTask = new VllmDetectTask();
        detectTask.setBusinessId(StringUtils.isNotEmpty(bo.getBusinessId())
            ? bo.getBusinessId() : UUID.randomUUID().toString());
        detectTask.setPrompt(bo.getPrompt());
        detectTask.setDetectType(VllmDetectType.IMAGE);
        detectTask.setTaskStatus(VllmDetectTaskStatus.WAIT);
        detectTask.setCallbackUrl(bo.getCallbackUrl());
        detectTask.setCallerType(VllmDetectCallerType.EXTERNAL);
        detectTask.setCallerId(bo.getCallerId());
        detectTask.setTaskSource(VllmDetectTaskSource.URL);
        detectTask.setTotalCount(bo.getImageUrls().size());
        detectTask.setCompletedCount(0);
        detectTask.setErrorCount(0);
        detectTask.setExt1(bo.getExt1());
        detectTask.setExt2(bo.getExt2());
        vllmDetectTaskMapper.insert(detectTask);
        final Long taskId = detectTask.getTaskId();

        // 2. 批量创建明细行
        for (String imageUrl : bo.getImageUrls()) {
            VllmDetectTaskLine line = new VllmDetectTaskLine();
            line.setTaskId(taskId);
            line.setOriginalImageUrl(imageUrl);
            line.setLineStatus(VllmDetectTaskStatus.WAIT);
            vllmDetectTaskLineMapper.insert(line);
        }

        // 3. 异步处理
        CompletableFuture.runAsync(() -> {
            try {
                processUrlBatch(taskId, bo);
            } catch (Exception e) {
                log.error("批量URL检测异步处理失败: taskId={}", taskId, e);
                VllmDetectTask t = vllmDetectTaskMapper.selectById(taskId);
                if (t != null) {
                    t.setTaskStatus(VllmDetectTaskStatus.ERROR);
                    vllmDetectTaskMapper.updateById(t);
                }
            }
        });

        return taskId;
    }

    /**
     * 批量处理URL图片
     */
    private void processUrlBatch(Long taskId, BatchUrlDetectBo bo) {
        VllmDetectTask detectTask = vllmDetectTaskMapper.selectById(taskId);
        if (detectTask == null) return;
        detectTask.setTaskStatus(VllmDetectTaskStatus.RUNNING);
        vllmDetectTaskMapper.updateById(detectTask);

        // 查询该任务的所有明细行
        List<VllmDetectTaskLine> lines = vllmDetectTaskLineMapper.selectList(
            new LambdaQueryWrapper<VllmDetectTaskLine>()
                .eq(VllmDetectTaskLine::getTaskId, taskId)
                .orderByAsc(VllmDetectTaskLine::getTaskLineId)
        );

        int completed = 0;
        int errors = 0;

        for (int i = 0; i < lines.size(); i++) {
            VllmDetectTaskLine line = lines.get(i);
            try {
                processUrlImageLine(taskId, line, bo.getPrompt());
                completed++;
            } catch (Exception e) {
                log.error("URL图片处理失败: taskLineId={}, url={}", line.getTaskLineId(), line.getOriginalImageUrl(), e);
                line.setLineStatus(VllmDetectTaskStatus.ERROR);
                line.setErrorMessage(e.getMessage());
                vllmDetectTaskLineMapper.updateById(line);
                errors++;
            }

            // 发送进度
            sendProgress(taskId, String.format(
                "{\"processed\": %d, \"total\": %d, \"completed\": %d, \"errors\": %d, \"status\": \"PROCESSING\"}",
                i + 1, lines.size(), completed, errors));
        }

        // 更新主任务统计
        detectTask = vllmDetectTaskMapper.selectById(taskId);
        if (detectTask != null) {
            detectTask.setCompletedCount(completed);
            detectTask.setErrorCount(errors);
            detectTask.setTaskStatus(VllmDetectTaskStatus.COMPLETED);
            detectTask.setCompleteTime(new java.util.Date());
            vllmDetectTaskMapper.updateById(detectTask);
        }

        sendProgress(taskId, String.format(
            "{\"processed\": %d, \"total\": %d, \"completed\": %d, \"errors\": %d, \"status\": \"COMPLETED\"}",
            lines.size(), lines.size(), completed, errors));
    }

    /**
     * 处理单张URL图片明细行
     */
    private void processUrlImageLine(Long taskId, VllmDetectTaskLine line, String prompt) throws Exception {
        long startTime = System.currentTimeMillis();

        // 标记处理中
        line.setLineStatus(VllmDetectTaskStatus.RUNNING);
        vllmDetectTaskLineMapper.updateById(line);

        // 1. 下载图片
        File tempImageFile = downloadToTempFile(line.getOriginalImageUrl());
        try {
            byte[] imageData = Files.readAllBytes(tempImageFile.toPath());

            // 2. 构建gRPC请求
            ImageInput imageInput = ImageInput.newBuilder()
                .setImageId(String.valueOf(line.getTaskLineId()))
                .setData(ByteString.copyFrom(imageData))
                .setMimeType("image/jpeg")
                .build();

            List<ImageInput> images = new ArrayList<>();
            images.add(imageInput);

            DetectRequest request = DetectRequest.newBuilder()
                .setPromptA(prompt)
                .addAllImages(images)
                .build();

            log.info("批量URL检测 - 发送gRPC请求: taskLineId={}", line.getTaskLineId());
            DetectResponse response = visionAgentServiceBlockingStub.detect(request);
            log.info("批量URL检测 - 收到gRPC响应: taskLineId={}", line.getTaskLineId());

            // 3. 处理检测结果并绘制
            String renderedImagePath = processDetectionResults(response, tempImageFile, line);

            // 4. 上传结果图到OSS
            if (renderedImagePath != null) {
                File renderedImageFile = new File(renderedImagePath);
                byte[] renderedBytes = Files.readAllBytes(renderedImageFile.toPath());
                String imageBase64 = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(renderedBytes);
                Long ossId = Base64ImageToOssUtils.uploadBase64ImageToOss(InferenceConstant.PROCESSED_MINIO_KEY, imageBase64);
                line.setProcessedImageOssId(ossId);
                renderedImageFile.delete();
            }

            // 5. 统计检测数量
            int detCount = 0;
            if (response.getResultsCount() > 0) {
                for (int i = 0; i < response.getResultsCount(); i++) {
                    detCount += response.getResults(i).getDetectionsCount();
                }
            }
            line.setDetectionCount(detCount);
            line.setLineStatus(VllmDetectTaskStatus.COMPLETED);

        } finally {
            tempImageFile.delete();
        }

        line.setProcessingTime(System.currentTimeMillis() - startTime);
        vllmDetectTaskLineMapper.updateById(line);
    }

    // ======================== 需求2：任务列表 + 任务详情 ========================

    /**
     * 分页查询任务列表
     */
    public TableDataInfo<VllmDetectTaskVo> listTasks(TaskQueryBo query, PageQuery pageQuery) {
        LambdaQueryWrapper<VllmDetectTask> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(StringUtils.isNotEmpty(query.getBusinessId()), VllmDetectTask::getBusinessId, query.getBusinessId());
        wrapper.eq(query.getTaskStatus() != null, VllmDetectTask::getTaskStatus, query.getTaskStatus());
        wrapper.eq(query.getDetectType() != null, VllmDetectTask::getDetectType, query.getDetectType());
        wrapper.eq(StringUtils.isNotEmpty(query.getCallerType()), VllmDetectTask::getCallerType, query.getCallerType());
        wrapper.eq(StringUtils.isNotEmpty(query.getTaskSource()), VllmDetectTask::getTaskSource, query.getTaskSource());
        wrapper.orderByDesc(VllmDetectTask::getCreateTime);

        Page<VllmDetectTaskVo> page = vllmDetectTaskMapper.selectVoPage(pageQuery.build(), wrapper);
        return TableDataInfo.build(page);
    }

    /**
     * 任务详情（含明细行）
     */
    public VllmDetectTaskDetailVo getTaskDetail(Long taskId) {
        VllmDetectTaskVo taskVo = vllmDetectTaskMapper.selectVoById(taskId);
        if (taskVo == null) {
            throw new RuntimeException("任务不存在: " + taskId);
        }

        List<VllmDetectTaskLineVo> lineVos = vllmDetectTaskLineMapper.selectVoList(
            new LambdaQueryWrapper<VllmDetectTaskLine>()
                .eq(VllmDetectTaskLine::getTaskId, taskId)
                .orderByAsc(VllmDetectTaskLine::getTaskLineId)
        );

        // 将ossId转换为URL
        for (VllmDetectTaskLineVo lineVo : lineVos) {
            // 暂时使用原有的ossService转换逻辑
        }

        VllmDetectTaskDetailVo detail = new VllmDetectTaskDetailVo();
        detail.setTask(taskVo);
        detail.setLines(lineVos);
        detail.setTotalCount(lineVos.size());

        int completedCount = 0;
        int errorCount = 0;
        for (VllmDetectTaskLineVo lv : lineVos) {
            if (lv.getLineStatus() == VllmDetectTaskStatus.COMPLETED) {
                completedCount++;
            } else if (lv.getLineStatus() == VllmDetectTaskStatus.ERROR) {
                errorCount++;
            }
        }
        detail.setCompletedCount(completedCount);
        detail.setErrorCount(errorCount);
        detail.setSuccessRate(lineVos.isEmpty() ? 0.0 : (completedCount * 100.0 / lineVos.size()));

        return detail;
    }
}

package org.dromara.visionagent.service;

import com.ai_service.v1.DetectRequest;
import com.ai_service.v1.DetectResponse;
import com.ai_service.v1.ImageInput;
import com.ai_service.v1.VisionAgentServiceGrpc;
import com.google.protobuf.ByteString;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.Java2DFrameConverter;
import org.bytedeco.opencv.global.opencv_imgproc;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.Point;
import org.bytedeco.opencv.opencv_core.Scalar;
import org.bytedeco.opencv.opencv_core.Size;
import org.dromara.common.core.service.OssService;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.json.utils.JsonUtils;
import org.dromara.common.oss.constant.InferenceConstant;
import org.dromara.system.util.Base64ImageToOssUtils;
import org.dromara.visionagent.domain.VllmDetectTask;
import org.dromara.visionagent.domain.VllmDetectTaskLine;
import org.dromara.visionagent.domain.bo.BatchUrlDetectBo;
import org.dromara.visionagent.domain.bo.BatchUrlDetectWithTagsBo;
import org.dromara.visionagent.domain.bo.DetectBo;
import org.dromara.visionagent.domain.bo.DetectWithTagsBo;
import org.dromara.visionagent.domain.bo.MediaFileBo;
import org.dromara.visionagent.domain.bo.TagGenerateBo;
import org.dromara.visionagent.domain.bo.TaskQueryBo;
import org.dromara.visionagent.domain.bo.VllmCallbackMessage;
import org.dromara.visionagent.domain.vo.DetectionBoxVo;
import org.dromara.visionagent.domain.vo.TagGenerateVo;
import org.dromara.visionagent.domain.vo.TagValidationVo;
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
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * VllmDetectTaskService
 *
 * @author zhanggaoxue
 * @since 2026-02-26  14:13:01
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class VllmDetectTaskService {

    private final VisionAgentServiceGrpc.VisionAgentServiceBlockingStub visionAgentServiceBlockingStub;
    private final VllmDetectTaskMapper vllmDetectTaskMapper;
    private final VllmDetectTaskLineMapper vllmDetectTaskLineMapper;
    private final OssService ossService;
    private final IVllmAsyncNotificationService asyncNotificationService;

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
        detectTask.setBusinessId(bo.getBusinessId() != null ? bo.getBusinessId() : UUID.randomUUID().toString());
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

        // 发送任务开始消息
        sendProgress(taskId, "{\"status\": \"STARTED\", \"message\": \"开始处理压缩包\"}");

        int processedCount = 0;
        int totalCount = countImagesInZip(zipFile);

        sendProgress(taskId, String.format("{\"status\": \"COUNTED\", \"totalCount\": %d, \"message\": \"共发现%d张图片\"}", totalCount, totalCount));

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

                // 发送单张图片开始处理消息
                sendProgress(taskId, String.format("{\"status\": \"IMAGE_START\", \"fileName\": \"%s\", \"processed\": %d, \"total\": %d}", 
                    fileName.replace("\"", "\\\""), processedCount + 1, totalCount));

                String imageUrl = processSingleImage(taskId, entry, zis, bo);

                processedCount++;
                
                // 发送单张图片处理完成消息（包含图片URL）
                sendProgress(taskId, String.format("{\"status\": \"IMAGE_COMPLETE\", \"fileName\": \"%s\", \"processed\": %d, \"total\": %d, \"processedImageUrl\": %s}", 
                    fileName.replace("\"", "\\\""), processedCount, totalCount, 
                    imageUrl != null ? "\"" + imageUrl.replace("\"", "\\\"") + "\"" : "null"));
            }
        }

        if (detectTask != null) {
            detectTask.setTaskStatus(VllmDetectTaskStatus.COMPLETED);
            vllmDetectTaskMapper.updateById(detectTask);
        }

        sendProgress(taskId, String.format("{\"status\": \"COMPLETED\", \"processed\": %d, \"total\": %d, \"message\": \"所有图片处理完成\"}", processedCount, totalCount));
    }

    /**
     * 统计压缩包中的图片数量
     */
    private int countImagesInZip(File zipFile) throws IOException {
        int count = 0;
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(zipFile.toPath()))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.isDirectory()) {
                    continue;
                }
                String lowerName = entry.getName().toLowerCase();
                if (lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") ||
                    lowerName.endsWith(".png") || lowerName.endsWith(".webp") || lowerName.endsWith(".bmp")) {
                    count++;
                }
            }
        }
        return count;
    }

    /**
     * 根据提示词生成标签列表（调用gRPC获取翻译后的英文标签）
     *
     * @param bo 标签生成请求
     * @return 标签生成结果
     */
    public TagGenerateVo generateTags(TagGenerateBo bo) {
        if (StringUtils.isEmpty(bo.getPrompt())) {
            throw new RuntimeException("提示词不能为空");
        }

        try {
            // 构建一个空的图片输入用于触发翻译
            ImageInput dummyImage = ImageInput.newBuilder()
                .setImageId("dummy")
                .setData(ByteString.copyFrom(new byte[0]))
                .setMimeType("image/jpeg")
                .build();

            DetectRequest request = DetectRequest.newBuilder()
                .setPromptA(bo.getPrompt())
                .addImages(dummyImage)
                .build();

            log.info("发送gRPC标签生成请求: prompt={}", bo.getPrompt());
            DetectResponse response = visionAgentServiceBlockingStub.detect(request);
            log.info("收到gRPC标签生成响应");

            // 提取翻译结果
            if (!response.hasTranslation()) {
                throw new RuntimeException("未获取到翻译结果");
            }

            com.ai_service.v1.PromptTranslationResult translation = response.getTranslation();

            TagGenerateVo result = new TagGenerateVo();
            result.setOriginalPrompt(translation.getOriginalPrompt());
            result.setEnglishTags(translation.getEnglishTagsList());
            result.setRawTranslation(translation.getRawTranslation());
            result.setConfidence(translation.getConfidence());

            // 转换标签验证结果
            if (translation.getTagValidationsCount() > 0) {
                List<TagValidationVo> validations = new ArrayList<>();
                for (com.ai_service.v1.TagValidation tv : translation.getTagValidationsList()) {
                    TagValidationVo vo = new TagValidationVo();
                    vo.setTag(tv.getTag());
                    vo.setIsValid(tv.getIsValid());
                    vo.setNormalizedTag(tv.getNormalizedTag());
                    vo.setReason(tv.getReason());
                    validations.add(vo);
                }
                result.setTagValidations(validations);
            }

            return result;
        } catch (Exception e) {
            log.error("生成标签失败", e);
            throw new RuntimeException("生成标签失败: " + e.getMessage(), e);
        }
    }

    /**
     * 带标签选择的压缩包检测
     *
     * @param file 压缩包文件
     * @param bo   检测请求（包含用户选择的标签）
     * @return 任务ID
     */
    public Long detectWithTags(MultipartFile file, DetectWithTagsBo bo) {
        if (bo.getSelectedTags() == null || bo.getSelectedTags().isEmpty()) {
            throw new RuntimeException("请选择至少一个标签");
        }

        VllmDetectTask detectTask = new VllmDetectTask();
        detectTask.setBusinessId(bo.getBusinessId() != null ? bo.getBusinessId() : UUID.randomUUID().toString());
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
        final List<String> selectedTags = bo.getSelectedTags();

        CompletableFuture.runAsync(() -> {
            try {
                processZipFileWithTags(taskId, savedZipFile, bo, selectedTags);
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

    private void processZipFileWithTags(Long taskId, File zipFile, DetectWithTagsBo bo, List<String> selectedTags) throws Exception {
        VllmDetectTask detectTask = vllmDetectTaskMapper.selectById(taskId);
        if (detectTask != null) {
            detectTask.setTaskStatus(VllmDetectTaskStatus.RUNNING);
            vllmDetectTaskMapper.updateById(detectTask);
        }

        // 发送任务开始消息
        sendProgress(taskId, "{\"status\": \"STARTED\", \"message\": \"开始处理压缩包（带标签）\"}");

        int processedCount = 0;
        int totalCount = countImagesInZip(zipFile);

        sendProgress(taskId, String.format("{\"status\": \"COUNTED\", \"totalCount\": %d, \"message\": \"共发现%d张图片\"}", totalCount, totalCount));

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

                // 发送单张图片开始处理消息
                sendProgress(taskId, String.format("{\"status\": \"IMAGE_START\", \"fileName\": \"%s\", \"processed\": %d, \"total\": %d}", 
                    fileName.replace("\"", "\\\""), processedCount + 1, totalCount));

                String imageUrl = processSingleImageWithTags(taskId, entry, zis, bo, selectedTags);

                processedCount++;
                
                // 发送单张图片处理完成消息（包含图片URL）
                sendProgress(taskId, String.format("{\"status\": \"IMAGE_COMPLETE\", \"fileName\": \"%s\", \"processed\": %d, \"total\": %d, \"processedImageUrl\": %s}", 
                    fileName.replace("\"", "\\\""), processedCount, totalCount, 
                    imageUrl != null ? "\"" + imageUrl.replace("\"", "\\\"") + "\"" : "null"));
            }
        }

        if (detectTask != null) {
            detectTask.setTaskStatus(VllmDetectTaskStatus.COMPLETED);
            vllmDetectTaskMapper.updateById(detectTask);
        }

        sendProgress(taskId, String.format("{\"status\": \"COMPLETED\", \"processed\": %d, \"total\": %d, \"message\": \"所有图片处理完成\"}", processedCount, totalCount));
    }

    /**
     * 处理单张图片（带标签筛选）
     * @return 处理后的图片URL，如果没有检测结果则返回null
     */
    private String processSingleImageWithTags(Long taskId, ZipEntry entry, ZipInputStream zis, DetectWithTagsBo bo, List<String> selectedTags) throws Exception {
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

        // 构建推理选项，设置标签白名单
        com.ai_service.v1.InferenceOptions options = com.ai_service.v1.InferenceOptions.newBuilder()
                .addAllTagWhitelist(selectedTags)
                .build();

        DetectRequest request = DetectRequest.newBuilder()
                .setPromptA(bo.getPrompt())
                .addAllImages(images)
                .setOptions(options)
                .build();

        log.info("发送gRPC请求（带标签筛选）");
        DetectResponse response = visionAgentServiceBlockingStub.detect(request);
        log.info("收到gRPC响应");

        File tempImageFile = new File(tempDir, "temp_" + System.currentTimeMillis() + "_" + entry.getName().replaceAll("[\\\\/:*?\"<>|]", "_"));
        Files.write(tempImageFile.toPath(), imageData);

        String renderedImagePath = processDetectionResults(response, tempImageFile, detectTaskLine);

        String processedImageUrl = null;
        if (renderedImagePath != null) {
            File renderedImageFile = new File(renderedImagePath);
            byte[] renderedBytes = Files.readAllBytes(renderedImageFile.toPath());
            String imageBase64 = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(renderedBytes);

            Long ossId = Base64ImageToOssUtils.uploadBase64ImageToOss(InferenceConstant.PROCESSED_MINIO_KEY, imageBase64);
            detectTaskLine.setProcessedImageOssId(ossId);
            
            // 获取处理后的图片URL
            if (ossId != null) {
                processedImageUrl = ossService.selectUrlByIds(String.valueOf(ossId));
            }

            renderedImageFile.delete();
        }

        tempImageFile.delete();
        vllmDetectTaskLineMapper.updateById(detectTaskLine);
        
        // 返回处理后的图片URL
        return processedImageUrl;
    }

    /**
     * 处理单张图片
     * @return 处理后的图片URL，如果没有检测结果则返回null
     */
    private String processSingleImage(Long taskId, ZipEntry entry, ZipInputStream zis, DetectBo bo) throws Exception {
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

        String processedImageUrl = null;
        if (renderedImagePath != null) {
            File renderedImageFile = new File(renderedImagePath);
            byte[] renderedBytes = Files.readAllBytes(renderedImageFile.toPath());
            String imageBase64 = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(renderedBytes);

            Long ossId = Base64ImageToOssUtils.uploadBase64ImageToOss(InferenceConstant.PROCESSED_MINIO_KEY, imageBase64);
            detectTaskLine.setProcessedImageOssId(ossId);
            
            // 获取处理后的图片URL
            if (ossId != null) {
                processedImageUrl = ossService.selectUrlByIds(String.valueOf(ossId));
            }

            renderedImageFile.delete();
        }

        tempImageFile.delete();
        vllmDetectTaskLineMapper.updateById(detectTaskLine);
        
        // 返回处理后的图片URL
        return processedImageUrl;
    }

    private void sendProgress(Long taskId, String message) {
        SseEmitter emitter = progressEmitters.get(taskId);
        if (emitter != null) {
            try {
                // 使用SSE事件格式发送，确保消息立即flush到客户端
                emitter.send(SseEmitter.event()
                    .name("progress")
                    .data(message)
                    .reconnectTime(3000));
                log.debug("SSE进度消息已发送: taskId={}, message={}", taskId, message);
            } catch (IOException e) {
                log.error("Failed to send SSE progress for taskId {}", taskId, e);
                progressEmitters.remove(taskId);
            }
        } else {
            log.warn("未找到taskId={}对应的SSE emitter，可能客户端已断开连接", taskId);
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

                // 4. 任务完成后，触发异步回调
                VllmDetectTask completedTask = vllmDetectTaskMapper.selectById(taskId);
                if (completedTask != null && StringUtils.isNotEmpty(completedTask.getCallbackUrl())) {
                    log.info("VLLM检测任务完成，准备回调: taskId={}, businessId={}",
                        taskId, completedTask.getBusinessId());
                    asyncNotificationService.notifyDownstream(completedTask);
                }
            } catch (Exception e) {
                log.error("批量URL检测异步处理失败: taskId={}", taskId, e);
                VllmDetectTask t = vllmDetectTaskMapper.selectById(taskId);
                if (t != null) {
                    t.setTaskStatus(VllmDetectTaskStatus.ERROR);
                    vllmDetectTaskMapper.updateById(t);

                    // 即使失败也要回调
                    if (StringUtils.isNotEmpty(t.getCallbackUrl())) {
                        asyncNotificationService.notifyDownstream(t);
                    }
                }
            }
        });

        return taskId;
    }

    /**
     * 带标签选择的批量URL媒体文件检测（支持图片和视频）
     */
    public Long batchUrlDetectWithTags(BatchUrlDetectWithTagsBo bo) {
        if (bo.getFileList() == null || bo.getFileList().isEmpty()) {
            throw new RuntimeException("fileList不能为空");
        }
        if (bo.getSelectedTags() == null || bo.getSelectedTags().isEmpty()) {
            throw new RuntimeException("请选择至少一个标签");
        }

        // 1. 创建主任务
        VllmDetectTask detectTask = new VllmDetectTask();
        detectTask.setBusinessId(StringUtils.isNotEmpty(bo.getBusinessId())
            ? bo.getBusinessId() : UUID.randomUUID().toString());
        detectTask.setPrompt(bo.getPrompt());
        // 根据文件列表判断检测类型，如果有视频则设置为VIDEO，否则为IMAGE
        boolean hasVideo = bo.getFileList().stream()
            .anyMatch(file -> "VIDEO".equalsIgnoreCase(file.getFileType()));
        detectTask.setDetectType(hasVideo ? VllmDetectType.VIDEO : VllmDetectType.IMAGE);
        detectTask.setTaskStatus(VllmDetectTaskStatus.WAIT);
        detectTask.setCallbackUrl(bo.getCallbackUrl());
        detectTask.setCallerType(VllmDetectCallerType.EXTERNAL);
        detectTask.setCallerId(bo.getCallerId());
        detectTask.setTaskSource(VllmDetectTaskSource.URL);
        detectTask.setTotalCount(bo.getFileList().size());
        detectTask.setCompletedCount(0);
        detectTask.setErrorCount(0);
        // 保存用户选择的标签（JSON格式）
        detectTask.setSelectedTags(JsonUtils.toJsonString(bo.getSelectedTags()));
        detectTask.setExt1(bo.getExt1());
        detectTask.setExt2(bo.getExt2());
        vllmDetectTaskMapper.insert(detectTask);
        final Long taskId = detectTask.getTaskId();

        // 2. 批量创建明细行
        for (MediaFileBo mediaFile : bo.getFileList()) {
            VllmDetectTaskLine line = new VllmDetectTaskLine();
            line.setTaskId(taskId);
            line.setOriginalImageUrl(mediaFile.getFileUrl());
            line.setLineStatus(VllmDetectTaskStatus.WAIT);
            vllmDetectTaskLineMapper.insert(line);
        }

        // 3. 异步处理
        final List<String> selectedTags = bo.getSelectedTags();
        CompletableFuture.runAsync(() -> {
            try {
                processMixedMediaBatchWithTags(taskId, bo, selectedTags);

                // 4. 任务完成后，触发异步回调
                VllmDetectTask completedTask = vllmDetectTaskMapper.selectById(taskId);
                if (completedTask != null && StringUtils.isNotEmpty(completedTask.getCallbackUrl())) {
                    log.info("VLLM检测任务完成，准备回调: taskId={}, businessId={}",
                        taskId, completedTask.getBusinessId());
                    asyncNotificationService.notifyDownstream(completedTask);
                }
            } catch (Exception e) {
                log.error("批量URL检测（带标签）异步处理失败: taskId={}", taskId, e);
                VllmDetectTask t = vllmDetectTaskMapper.selectById(taskId);
                if (t != null) {
                    t.setTaskStatus(VllmDetectTaskStatus.ERROR);
                    vllmDetectTaskMapper.updateById(t);

                    // 即使失败也要回调
                    if (StringUtils.isNotEmpty(t.getCallbackUrl())) {
                        asyncNotificationService.notifyDownstream(t);
                    }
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

    /**
     * 处理单张URL图片明细行（带标签筛选）
     */
    private void processUrlImageLineWithTags(Long taskId, VllmDetectTaskLine line, String prompt, List<String> selectedTags) throws Exception {
        long startTime = System.currentTimeMillis();
        DetectResponse response = null; // 提升作用域，供回调使用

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

            // 构建推理选项，设置标签白名单
            com.ai_service.v1.InferenceOptions options = com.ai_service.v1.InferenceOptions.newBuilder()
                .addAllTagWhitelist(selectedTags)
                .build();

            DetectRequest request = DetectRequest.newBuilder()
                .setPromptA(prompt)
                .addAllImages(images)
                .setOptions(options)
                .build();

            log.info("批量URL检测（带标签） - 发送gRPC请求: taskLineId={}, selectedTags={}", line.getTaskLineId(), selectedTags);
            response = visionAgentServiceBlockingStub.detect(request);

            // TODO: 模拟gRPC调用结果 - 用于流程调试（构造带检测框的假数据）
//            com.ai_service.v1.Label label1 = com.ai_service.v1.Label.newBuilder()
//                .setName(selectedTags.isEmpty() ? "person" : selectedTags.get(0))
//                .setScore(0.65f)
//                .build();
//
//            com.ai_service.v1.Label label2 = com.ai_service.v1.Label.newBuilder()
//                .setName(selectedTags.size() > 1 ? selectedTags.get(1) : "car")
//                .setScore(0.65f)
//                .build();
//
//            com.ai_service.v1.BoundingBox box1 = com.ai_service.v1.BoundingBox.newBuilder()
//                .setX1(100.0f)
//                .setY1(150.0f)
//                .setX2(300.0f)
//                .setY2(400.0f)
//                .build();
//
//            com.ai_service.v1.BoundingBox box2 = com.ai_service.v1.BoundingBox.newBuilder()
//                .setX1(400.0f)
//                .setY1(200.0f)
//                .setX2(600.0f)
//                .setY2(450.0f)
//                .build();
//
//            com.ai_service.v1.Detection detection1 = com.ai_service.v1.Detection.newBuilder()
//                .setBox(box1)
//                .setScore(0.92f)
//                .addLabels(label1)
//                .build();
//
//            com.ai_service.v1.Detection detection2 = com.ai_service.v1.Detection.newBuilder()
//                .setBox(box2)
//                .setScore(0.87f)
//                .addLabels(label2)
//                .build();
//
//            com.ai_service.v1.ImageDetections imageDetections = com.ai_service.v1.ImageDetections.newBuilder()
//                .setImageId(String.valueOf(line.getTaskLineId()))
//                .addDetections(detection1)
//                .addDetections(detection2)
//                .build();
//
//            response = DetectResponse.newBuilder()
//                .addResults(imageDetections)
//                .build();

            log.info("批量URL检测（带标签） - 收到gRPC响应（模拟，2个检测框）: taskLineId={}", line.getTaskLineId());

            // 结果框过滤
            response = filterDetectionResults(response, selectedTags);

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

        // 6. 单帧回调（通过Redis MQ串行处理）
        // 判断回调条件：有检测结果且有回调URL
        if (line.getDetectionCount() != null && line.getDetectionCount() > 0) {
            try {
                VllmDetectTask task = vllmDetectTaskMapper.selectById(taskId);
                if (task != null && StringUtils.isNotEmpty(task.getCallbackUrl())) {
                    // 提取检测框信息
                    List<DetectionBoxVo> detectionBoxes = extractDetectionBoxes(response);

                    VllmCallbackMessage callbackMessage = VllmCallbackMessage.builder()
                        .taskId(taskId)
                        .businessId(task.getBusinessId())
                        .taskLineId(line.getTaskLineId())
                        .originalFileUrl(line.getOriginalImageUrl())
                        .processedImageOssId(line.getProcessedImageOssId())
                        .detectionCount(line.getDetectionCount())
                        .processingTime(line.getProcessingTime())
                        .callbackUrl(task.getCallbackUrl())
                        .callerId(task.getCallerId())
                        .prompt(prompt)
                        .ext1(task.getExt1())
                        .ext2(task.getExt2())
                        .detectionBoxes(detectionBoxes)
                        .build();

                    asyncNotificationService.notifySingleResult(callbackMessage);
                    log.info("单帧回调消息已推送: taskLineId={}, detectionCount={}, boxesCount={}",
                        line.getTaskLineId(), line.getDetectionCount(), detectionBoxes.size());
                }
            } catch (Exception e) {
                log.error("单帧回调消息推送失败: taskLineId={}", line.getTaskLineId(), e);
            }
        }
    }

    /**
     * 从 gRPC 响应中提取检测框列表
     *
     * @param response gRPC 检测结果响应
     * @return 检测框列表
     */
    private List<DetectionBoxVo> extractDetectionBoxes(DetectResponse response) {
        List<DetectionBoxVo> boxes = new ArrayList<>();

        if (response == null || response.getResultsCount() == 0) {
            return boxes;
        }

        // 遍历每张图片的检测结果
        for (int i = 0; i < response.getResultsCount(); i++) {
            com.ai_service.v1.ImageDetections imageDetection = response.getResults(i);

            // 遍历每个检测框
            for (int j = 0; j < imageDetection.getDetectionsCount(); j++) {
                com.ai_service.v1.Detection detection = imageDetection.getDetections(j);
                com.ai_service.v1.BoundingBox box = detection.getBox();

                // 获取第一个标签（可能有多个标签）
                String labelName = "";
                if (detection.getLabelsCount() > 0) {
                    labelName = detection.getLabels(0).getName();
                }

                // 构建检测框VO
                DetectionBoxVo boxVo = DetectionBoxVo.builder()
                    .labelName(labelName)
                    .score(detection.getScore())
                    .detectionId(detection.getDetectionId())
                    // XYXY 格式坐标
                    .x1(box.getX1())
                    .y1(box.getY1())
                    .x2(box.getX2())
                    .y2(box.getY2())
                    // XYWH 格式坐标（计算得出）
                    .x(box.getX1())
                    .y(box.getY1())
                    .width(box.getX2() - box.getX1())
                    .height(box.getY2() - box.getY1())
                    .build();

                boxes.add(boxVo);
            }
        }

        log.debug("提取检测框数量: {}", boxes.size());
        return boxes;
    }

    /**
     * 处理批量URL检测（带标签筛选）
     */
    private void processUrlBatchWithTags(Long taskId, BatchUrlDetectWithTagsBo bo, List<String> selectedTags) {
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
                processUrlImageLineWithTags(taskId, line, bo.getPrompt(), selectedTags);
                completed++;
            } catch (Exception e) {
                log.error("URL图片处理失败（带标签）: taskLineId={}, url={}", line.getTaskLineId(), line.getOriginalImageUrl(), e);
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
     * 处理混合媒体文件批量检测（支持图片和视频，带标签筛选）
     */
    private void processMixedMediaBatchWithTags(Long taskId, BatchUrlDetectWithTagsBo bo, List<String> selectedTags) {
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
                // 根据文件类型分别处理
                String fileUrl = line.getOriginalImageUrl();
                if (isVideoFile(fileUrl)) {
                    // 处理视频文件
                    processUrlVideoLineWithTags(taskId, line, bo.getPrompt(), selectedTags);
                } else {
                    // 处理图片文件
                    processUrlImageLineWithTags(taskId, line, bo.getPrompt(), selectedTags);
                }
                completed++;
            } catch (Exception e) {
                log.error("URL媒体文件处理失败（带标签）: taskLineId={}, url={}",
                    line.getTaskLineId(), line.getOriginalImageUrl(), e);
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
     * 判断是否为视频文件
     */
    private boolean isVideoFile(String fileUrl) {
        if (StringUtils.isEmpty(fileUrl)) {
            return false;
        }
        String lowerUrl = fileUrl.toLowerCase();
        return lowerUrl.endsWith(".mp4") || lowerUrl.endsWith(".avi") ||
               lowerUrl.endsWith(".mov") || lowerUrl.endsWith(".mkv") ||
               lowerUrl.endsWith(".flv") || lowerUrl.endsWith(".wmv");
    }

    /**
     * 处理单个URL视频文件（带标签筛选）
     */
    private void processUrlVideoLineWithTags(Long taskId, VllmDetectTaskLine line, String prompt, List<String> selectedTags) throws Exception {
        long startTime = System.currentTimeMillis();

        // 标记处理中
        line.setLineStatus(VllmDetectTaskStatus.RUNNING);
        vllmDetectTaskLineMapper.updateById(line);

        File tempVideoFile = null;
        FFmpegFrameGrabber grabber = null;
        Java2DFrameConverter converter = null;

        try {
            // 1. 下载视频到临时文件
            tempVideoFile = downloadToTempFile(line.getOriginalImageUrl());
            if (tempVideoFile == null || !tempVideoFile.exists()) {
                throw new RuntimeException("视频文件下载失败: " + line.getOriginalImageUrl());
            }

            log.info("视频文件下载完成: {}, 大小: {} bytes", tempVideoFile.getAbsolutePath(), tempVideoFile.length());

            // 2. 使用 FFmpegFrameGrabber 打开视频文件
            grabber = new FFmpegFrameGrabber(tempVideoFile.getAbsolutePath());
            grabber.start();
            converter = new Java2DFrameConverter();

            // 获取视频信息
            int frameCount = grabber.getLengthInFrames();
            double fps = grabber.getFrameRate();
            int width = grabber.getImageWidth();
            int height = grabber.getImageHeight();

            log.info("视频信息: 总帧数={}, FPS={}, 分辨率={}x{}, 时长约={}秒",
                frameCount, fps, width, height, fps > 0 ? frameCount / fps : 0);

            // 3. 计算抽帧间隔（每5帧抽取1帧，可根据需要调整）
            int frameInterval = 5;
            log.info("抽帧间隔: 每{}帧抽取 1 帧", frameInterval);

            int processedFrameCount = 0;
            int detectedFrameCount = 0;
            int totalDetectionBoxes = 0;
            int frameNumber = 0;

            // 4. 逐帧处理
            while (true) {
                // 读取帧
                org.bytedeco.javacv.Frame frame = grabber.grabImage();
                if (frame == null) {
                    log.info("视频读取结束: taskLineId={}, 总帧数={}, 处理帧数={}",
                        line.getTaskLineId(), frameCount, processedFrameCount);
                    break;
                }

                // 按间隔抽帧处理
                if (frameNumber % frameInterval == 0) {
                    try {
                        // 将 Frame 转换为 BufferedImage
                        BufferedImage bufferedImage = converter.getBufferedImage(frame);
                        if (bufferedImage == null) {
                            frameNumber++;
                            continue;
                        }

                        // 将 BufferedImage 转换为 JPEG 字节数组
                        byte[] jpegBytes;
                        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
                            ImageIO.write(bufferedImage, "jpg", baos);
                            jpegBytes = baos.toByteArray();
                        }

                        if (jpegBytes != null && jpegBytes.length > 0) {
                            // 构建 gRPC 请求
                            ImageInput imageInput = ImageInput.newBuilder()
                                .setImageId(String.valueOf(line.getTaskLineId()) + "_frame_" + frameNumber)
                                .setData(ByteString.copyFrom(jpegBytes))
                                .setMimeType("image/jpeg")
                                .build();

                            List<ImageInput> images = new ArrayList<>();
                            images.add(imageInput);

                            // 构建推理选项，设置标签白名单
                            com.ai_service.v1.InferenceOptions options = com.ai_service.v1.InferenceOptions.newBuilder()
                                .addAllTagWhitelist(selectedTags)
                                .build();

                            DetectRequest request = DetectRequest.newBuilder()
                                .setPromptA(prompt)
                                .addAllImages(images)
                                .setOptions(options)
                                .build();

                            log.debug("视频帧检测 - 发送gRPC请求: taskLineId={}, frame={}",
                                line.getTaskLineId(), frameNumber);
                            DetectResponse response = visionAgentServiceBlockingStub.detect(request);

                            // TODO: 模拟gRPC调用结果 - 用于流程调试（构造带检测框的假数据）
////                            com.ai_service.v1.Label label1 = com.ai_service.v1.Label.newBuilder()
////                                .setName(selectedTags.isEmpty() ? "person" : selectedTags.get(0))
////                                .setScore(0.65f)
////                                .build();
////
////                            com.ai_service.v1.BoundingBox box1 = com.ai_service.v1.BoundingBox.newBuilder()
////                                .setX1(120.0f)
////                                .setY1(180.0f)
////                                .setX2(320.0f)
////                                .setY2(420.0f)
////                                .build();
////
////                            com.ai_service.v1.Detection detection1 = com.ai_service.v1.Detection.newBuilder()
////                                .setBox(box1)
////                                .setScore(0.90f)
////                                .addLabels(label1)
////                                .build();
////
////                            com.ai_service.v1.ImageDetections imageDetections = com.ai_service.v1.ImageDetections.newBuilder()
////                                .setImageId(String.valueOf(line.getTaskLineId()) + "_frame_" + frameNumber)
////                                .addDetections(detection1)
////                                .build();
//
//                            DetectResponse response = DetectResponse.newBuilder()
//                                .addResults(imageDetections)
//                                .build();

                            log.debug("视频帧检测 - 收到gRPC响应（模拟，1个检测框）: taskLineId={}, frame={}",
                                line.getTaskLineId(), frameNumber);

                            // 结果框过滤
                            response = filterDetectionResults(response, selectedTags);

                            // 检查是否有检测结果
                            boolean hasDetections = false;
                            int frameBoxCount = 0;
                            if (response.getResultsCount() > 0) {
                                for (int i = 0; i < response.getResultsCount(); i++) {
                                    frameBoxCount += response.getResults(i).getDetectionsCount();
                                }
                                hasDetections = frameBoxCount > 0;
                            }

                            // 如果有检测结果，进行下游告警回调
                            if (hasDetections) {
                                detectedFrameCount++;
                                totalDetectionBoxes += frameBoxCount;

                                log.info("视频帧检测到目标: taskLineId={}, frame={}, 检测框数量={}",
                                    line.getTaskLineId(), frameNumber, frameBoxCount);

                                // 绘制检测结果
                                File tempFrameFile = File.createTempFile("frame_" + frameNumber + "_", ".jpg", new File(tempDir));
                                Files.write(tempFrameFile.toPath(), jpegBytes);

                                Long ossId = null;
                                try {
                                    String renderedImagePath = processDetectionResults(response, tempFrameFile, line);

                                    // 上传结果图到OSS
                                    if (renderedImagePath != null) {
                                        File renderedImageFile = new File(renderedImagePath);
                                        byte[] renderedBytes = Files.readAllBytes(renderedImageFile.toPath());
                                        String imageBase64 = "data:image/jpeg;base64," + Base64.getEncoder().encodeToString(renderedBytes);
                                        ossId = Base64ImageToOssUtils.uploadBase64ImageToOss(InferenceConstant.PROCESSED_MINIO_KEY, imageBase64);

                                        // 记录当前帧的检测结果
                                        log.info("视频帧检测结果已上传: taskLineId={}, frame={}, ossId={}",
                                            line.getTaskLineId(), frameNumber, ossId);

                                        renderedImageFile.delete();
                                    }
                                } finally {
                                    tempFrameFile.delete();
                                }

                                // 单帧回调（通过Redis MQ串行处理）
                                try {
                                    VllmDetectTask task = vllmDetectTaskMapper.selectById(taskId);
                                    if (task != null && StringUtils.isNotEmpty(task.getCallbackUrl())) {
                                        // 提取检测框信息
                                        List<DetectionBoxVo> detectionBoxes = extractDetectionBoxes(response);

                                        VllmCallbackMessage callbackMessage = VllmCallbackMessage.builder()
                                            .taskId(taskId)
                                            .businessId(task.getBusinessId())
                                            .taskLineId(line.getTaskLineId())
                                            .originalFileUrl(line.getOriginalImageUrl() + "#frame=" + frameNumber)
                                            .processedImageOssId(ossId)
                                            .detectionCount(frameBoxCount)
                                            .processingTime(System.currentTimeMillis() - startTime)
                                            .callbackUrl(task.getCallbackUrl())
                                            .callerId(task.getCallerId())
                                            .prompt(prompt)
                                            .ext1(task.getExt1())
                                            .ext2(task.getExt2())
                                            .detectionBoxes(detectionBoxes)
                                            .build();

                                        asyncNotificationService.notifySingleResult(callbackMessage);
                                        log.info("视频帧回调消息已推送: taskLineId={}, frame={}, detectionCount={}, boxesCount={}",
                                            line.getTaskLineId(), frameNumber, frameBoxCount, detectionBoxes.size());
                                    }
                                } catch (Exception e) {
                                    log.error("视频帧回调消息推送失败: taskLineId={}, frame={}",
                                        line.getTaskLineId(), frameNumber, e);
                                }
                            }

                            processedFrameCount++;

                            // 每处理 50 帧记录一次进度
                            if (processedFrameCount % 50 == 0) {
                                log.info("视频处理进度: taskLineId={}, 已处理帧数={}",
                                    line.getTaskLineId(), processedFrameCount);

                                // 发送进度更新
                                sendProgress(taskId, String.format(
                                    "{\"processedFrames\": %d, \"detectedFrames\": %d, \"totalBoxes\": %d, \"status\": \"PROCESSING\"}",
                                    processedFrameCount, detectedFrameCount, totalDetectionBoxes));
                            }
                        }
                    } catch (Exception e) {
                        log.error("处理视频帧失败: taskLineId={}, frame={}",
                            line.getTaskLineId(), frameNumber, e);
                        // 继续处理下一帧，不中断整个视频处理
                    }
                }

                frameNumber++;
            }

            // 5. 更新任务明细状态
            line.setDetectionCount(totalDetectionBoxes);
            line.setLineStatus(VllmDetectTaskStatus.COMPLETED);
            line.setProcessingTime(System.currentTimeMillis() - startTime);

            log.info("视频文件处理完成: taskLineId={}, 总帧数={}, 处理帧数={}, 检测到目标的帧数={}, 总检测框数={}",
                line.getTaskLineId(), frameCount, processedFrameCount, detectedFrameCount, totalDetectionBoxes);

            // 发送最终进度
            sendProgress(taskId, String.format(
                "{\"processedFrames\": %d, \"detectedFrames\": %d, \"totalBoxes\": %d, \"status\": \"COMPLETED\"}",
                processedFrameCount, detectedFrameCount, totalDetectionBoxes));

        } catch (Exception e) {
            log.error("视频处理失败: taskLineId={}, url={}", line.getTaskLineId(), line.getOriginalImageUrl(), e);
            line.setLineStatus(VllmDetectTaskStatus.ERROR);
            line.setErrorMessage(e.getMessage());
            throw e;
        } finally {
            // 释放资源
            if (converter != null) {
                try {
                    converter.close();
                } catch (Exception e) {
                    log.warn("关闭转换器失败", e);
                }
            }
            if (grabber != null) {
                try {
                    grabber.stop();
                    grabber.release();
                } catch (Exception e) {
                    log.warn("释放抓取器失败", e);
                }
            }
            if (tempVideoFile != null && tempVideoFile.exists()) {
                tempVideoFile.delete();
            }
        }

        vllmDetectTaskLineMapper.updateById(line);
    }

    /**
     * 过滤检测结果，只保留用户选择的标签
     *
     * @param response     原始检测结果
     * @param selectedTags 用户选择的标签列表
     * @return 过滤后的检测结果
     */
    private DetectResponse filterDetectionResults(DetectResponse response, List<String> selectedTags) {
        if (selectedTags == null || selectedTags.isEmpty()) {
            return response;
        }

        // 如果没有检测结果，直接返回
        if (response.getResultsCount() == 0) {
            return response;
        }

        log.info("开始过滤检测结果，保留标签: {}", selectedTags);

        // 构建新的检测结果
        com.ai_service.v1.DetectResponse.Builder responseBuilder = com.ai_service.v1.DetectResponse.newBuilder();

        // 遍历每张图片的检测结果
        for (int i = 0; i < response.getResultsCount(); i++) {
            com.ai_service.v1.ImageDetections imageDetection = response.getResults(i);
            com.ai_service.v1.ImageDetections.Builder imageDetectionBuilder =
                com.ai_service.v1.ImageDetections.newBuilder()
                    .setImageId(imageDetection.getImageId());

            int originalDetCount = imageDetection.getDetectionsCount();
            int filteredDetCount = 0;

            // 遍历每个检测框
            for (int j = 0; j < originalDetCount; j++) {
                com.ai_service.v1.Detection detection = imageDetection.getDetections(j);

                // 检查该检测框是否包含用户选择的标签
                boolean shouldKeep = false;
                for (int k = 0; k < detection.getLabelsCount(); k++) {
                    com.ai_service.v1.Label label = detection.getLabels(k);
                    if (selectedTags.contains(label.getName())) {
                        shouldKeep = true;
                        break;
                    }
                }

                // 如果检测框包含用户选择的标签，则保留
                if (shouldKeep) {
                    imageDetectionBuilder.addDetections(detection);
                    filteredDetCount++;
                }
            }

            // 只有当有保留的检测框时，才添加到结果中
            if (filteredDetCount > 0) {
                responseBuilder.addResults(imageDetectionBuilder.build());
                log.debug("图片ID: {}, 原始检测框: {}, 过滤后检测框: {}",
                    imageDetection.getImageId(), originalDetCount, filteredDetCount);
            } else {
                log.debug("图片ID: {}, 所有检测框都被过滤掉", imageDetection.getImageId());
            }
        }

        // 复制其他字段（如果有）
        if (response.hasTranslation()) {
            responseBuilder.setTranslation(response.getTranslation());
        }
        for (int i = 0; i < response.getRenderedImagesCount(); i++) {
            responseBuilder.addRenderedImages(response.getRenderedImages(i));
        }

        DetectResponse filteredResponse = responseBuilder.build();

        int totalOriginal = response.getResultsList().stream()
            .mapToInt(r -> r.getDetectionsCount())
            .sum();
        int totalFiltered = filteredResponse.getResultsList().stream()
            .mapToInt(r -> r.getDetectionsCount())
            .sum();

        log.info("检测结果过滤完成，原始检测框总数: {}, 过滤后检测框总数: {}",
            totalOriginal, totalFiltered);

        return filteredResponse;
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

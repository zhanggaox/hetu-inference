package org.dromara.train.controller;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.common.core.domain.R;
import org.dromara.train.domain.dto.VideoFrameConfig;
import org.dromara.train.domain.dto.VideoFrameRequest;
import org.dromara.train.domain.dto.VideoFrameResponse;
import org.dromara.train.service.VideoFrameService;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * 视频抽帧控制器
 *
 * @author hetu
 */
@Slf4j
@Validated
@RequiredArgsConstructor
@RestController
@RequestMapping("/train/video-frame")
public class VideoFrameController {

    private final VideoFrameService videoFrameService;

    /**
     * 读取指定文件夹内所有视频文件
     *
     * @param folderPath 文件夹路径
     * @return 视频文件列表
     */
    @GetMapping("/list-videos")
    public R<List<String>> listVideos(@RequestParam String folderPath) {
        List<String> videoFiles = videoFrameService.listVideoFiles(folderPath);
        return R.ok(videoFiles);
    }

    /**
     * 单个视频抽帧
     *
     * @param config 视频配置
     * @return 抽帧结果
     */
    @PostMapping("/extract")
    public R<VideoFrameResponse> extractFrames(@Valid @RequestBody VideoFrameConfig config) {
        VideoFrameResponse result = videoFrameService.extractFrames(config);

        if ("failed".equals(result.getStatus())) {
            return R.fail(result.getErrorMessage());
        }

        return R.ok(result);
    }

    /**
     * 批量视频抽帧(同步)
     *
     * @param request 抽帧请求参数
     * @return 抽帧结果列表
     */
    @PostMapping("/batch-extract")
    public R<List<VideoFrameResponse>> batchExtractFrames(@Valid @RequestBody VideoFrameRequest request) {
        List<VideoFrameResponse> results = videoFrameService.batchExtractFrames(
            request.getVideoFolder(),
            request.getVideoConfigs()
        );
        return R.ok(results);
    }

    /**
     * 批量视频抽帧(异步,带进度推送)
     *
     * @param request 抽帧请求参数
     * @return 任务ID
     */
    @PostMapping("/batch-extract-async")
    public R<Map<String, String>> batchExtractFramesAsync(@Valid @RequestBody VideoFrameRequest request) {
        CompletableFuture<String> future = videoFrameService.batchExtractFramesAsync(
            request.getVideoFolder(),
            request.getVideoConfigs()
        );

        Map<String, String> result = new HashMap<>();
        try {
            String taskId = future.get(); // 等待获取taskId
            result.put("taskId", taskId);
            result.put("message", "任务已提交,请通过WebSocket监听进度");
            result.put("websocketUrl", "/ws/video-frame");
        } catch (Exception e) {
            return R.fail("任务提交失败: " + e.getMessage());
        }

        return R.ok(result);
    }

    /**
     * 根据文件扩展名确定视频类型
     */
    private String getVideoContentType(String fileName) {
        if (fileName.endsWith(".mp4")) {
            return "video/mp4";
        } else if (fileName.endsWith(".avi")) {
            return "video/x-msvideo";
        } else if (fileName.endsWith(".mov")) {
            return "video/quicktime";
        } else if (fileName.endsWith(".wmv")) {
            return "video/x-ms-wmv";
        } else if (fileName.endsWith(".flv")) {
            return "video/x-flv";
        } else if (fileName.endsWith(".mkv")) {
            return "video/x-matroska";
        } else {
            return "application/octet-stream";
        }
    }
}

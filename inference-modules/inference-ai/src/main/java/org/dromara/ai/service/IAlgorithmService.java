package org.dromara.ai.service;

// 已弃用 gRPC/Proto
// import ai.Ai;
import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;

import java.io.File;

/**
 * IAlgorithmService
 *
 * @author zhanggaoxue
 * @since 2025-08-19  11:02:42
 */
public interface IAlgorithmService {
    /**
     * 处理图片并返回结果
     */
    void processImage(CameraVo camera, ImageProcessingTask task, byte[] jpegBytes);

    /**
     * 处理对比图片并返回结果
     */
    void processComparisonImage(CameraVo camera, ImageProcessingTask task, byte[] jpegBytes, byte[] comparisonFile);

    /**
     * 处理视频并返回结果
     */
    void processVideo(Long taskId, String cameraId, String videoStreamUrl);

    /**
     * 停止视频处理
     */
    void stopProcessVideo(Long taskId);

    /**
     * 开启/停止 直播
     */
    void changePushByTask(Long vTaskId, boolean push);

    /**
     * 插件处理图片并返回结果（已改为 AnalysisResultVo）
     */
    AnalysisResultVo doProcessImageForPlugin(CameraVo camera, Long taskId, String frameIndex, byte[] jpegBytes, Long sceneId);
}

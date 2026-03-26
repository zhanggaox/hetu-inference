package org.dromara.ai.service;

import org.bytedeco.opencv.opencv_core.Mat;
import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.runtime.FrameBytes;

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
    int processImage(CameraVo camera, ImageProcessingTask task, byte[] jpegBytes);

    /**
     * 处理对比图片并返回结果
     */
    void processComparisonImage(CameraVo camera, ImageProcessingTask task, byte[] jpegBytes, byte[] comparisonFile);

    /**
     * 处理视频流并返回结果
     */
    void processVideoStream(Long taskId, String cameraId, String videoStreamUrl);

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
    AnalysisResultVo doProcessImageForPlugin(CameraVo camera, Long taskId, FrameBytes frameBytes, Mat mat, Long sceneId);

    /**
     * 处理视频文件
     */
    void processVideoFile(Long taskId, String cameraId, String videoFileUrl, Long batchTaskItemId);
}

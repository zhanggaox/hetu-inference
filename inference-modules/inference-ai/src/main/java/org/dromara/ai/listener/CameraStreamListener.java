package org.dromara.ai.listener;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.VideoProcessingTask;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.StreamCheckResult;
import org.dromara.ai.enumeration.CameraStatus;
import org.dromara.ai.enumeration.VideoConfigMode;
import org.dromara.ai.event.CameraStreamEvent;
import org.dromara.ai.event.CameraStreamJobEvent;
import org.dromara.ai.event.VideoTaskParallelStreamEvent;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.IVideoProcessingTaskService;
import org.dromara.ai.util.CameraUtils;
import org.dromara.common.core.utils.SpringUtils;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionalEventListener;

import org.bytedeco.javacv.FFmpegFrameGrabber;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.TimeUnit;

/**
 * 摄像头视频事件监听器
 *
 * @author zhanggaoxue
 * @since 2025-09-16  14:22:24
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CameraStreamListener {
    private final ICameraService cameraService;
    private final IVideoProcessingTaskService videoTaskService;

    @Async
    @TransactionalEventListener(CameraStreamEvent.class)
    public void handleCameraStreamCheck(CameraStreamEvent event) {
        String cameraId = (String) event.getSource();
        try {
            log.info("开始检测摄像头视频流: cameraId={}", cameraId);

            CameraVo camera = cameraService.getCameraById(cameraId);
            if (camera == null) {
                log.warn("摄像头不存在: cameraId={}", cameraId);
                return;
            }

            // 检查视频流地址
            String streamUrl = camera.getStreamUrl();
            StreamCheckResult streamCheckResult = checkStreamWithFFmpeg(streamUrl);

            // 如果FFmpeg检测失败，尝试HTTP检测作为备用方案
            if (!streamCheckResult.isAvailable()) {
                log.warn("FFmpeg检测失败，尝试HTTP检测: cameraId={}", cameraId);
                streamCheckResult = checkStreamWithHttp(streamUrl);
            }

            // 只有在完全不可用时才标记为错误
            if (!streamCheckResult.isAvailable()) {
                // 视频流不可用，更新摄像头状态为错误
                log.error("视频流检测失败: cameraId={}, url={}, available={}, validFormat={}, stable={}",
                    cameraId, streamUrl, streamCheckResult.isAvailable(), streamCheckResult.isValidFormat(), streamCheckResult.isStable());
                cameraService.updateCameraStatus(cameraId, CameraStatus.ERROR);
                return;
            }

            // 根据场景配置创建任务
            createTasksForCamera(camera);
            // 视频流检测通过，更新摄像头状态为待分析
            cameraService.updateCameraStatus(cameraId, CameraStatus.WAIT);
            log.info("视频流检测通过: cameraId={}", cameraId);
            if (camera.getConfigMode().equals(VideoConfigMode.REALTIME)) {
                processVideoTaskInRealTime(camera);
            }
        } catch (Exception e) {
            log.error("处理摄像头视频流检测事件失败: cameraId={}", cameraId, e);
            // 更新摄像头状态为错误
            cameraService.updateCameraStatus(cameraId, CameraStatus.ERROR);
        }
    }

    @Async
    @EventListener(CameraStreamJobEvent.class)
    @Transactional(rollbackFor = Exception.class, propagation = Propagation.REQUIRES_NEW)
    public void handleCameraStreamJobCheck(CameraStreamJobEvent event) {
        String cameraId = (String) event.getSource();
        try {
            log.info("开始检测摄像头视频流: cameraId={}", cameraId);

            CameraVo camera = cameraService.getCameraById(cameraId);
            if (camera == null) {
                log.warn("摄像头不存在: cameraId={}", cameraId);
                return;
            }

            // 检查视频流地址
            String streamUrl = camera.getStreamUrl();
            StreamCheckResult streamCheckResult = checkStreamWithFFmpeg(streamUrl);

            // 如果FFmpeg检测失败，尝试HTTP检测作为备用方案
            if (!streamCheckResult.isAvailable()) {
                log.warn("FFmpeg检测失败，尝试HTTP检测: cameraId={}", cameraId);
                streamCheckResult = checkStreamWithHttp(streamUrl);
            }

            // 只有在完全不可用时才标记为错误
            if (!streamCheckResult.isAvailable()) {
                // 视频流不可用，更新摄像头状态为错误
                log.error("视频流检测失败: cameraId={}, url={}, available={}, validFormat={}, stable={}",
                    cameraId, streamUrl, streamCheckResult.isAvailable(), streamCheckResult.isValidFormat(), streamCheckResult.isStable());
                cameraService.updateCameraStatus(cameraId, CameraStatus.ERROR);
                return;
            }

            // 根据场景配置创建任务
            createTasksForCamera(camera);
            log.info("视频流检测通过: cameraId={}", cameraId);
            processVideoTaskInRealTime(camera);
        } catch (Exception e) {
            log.error("处理摄像头视频流检测事件失败: cameraId={}", cameraId, e);
            // 更新摄像头状态为错误
            cameraService.updateCameraStatus(cameraId, CameraStatus.ERROR);
        }
    }

    /**
     * 为摄像头创建任务
     *
     * @param camera 摄像头信息
     */
    public void createTasksForCamera(CameraVo camera) {
        try {
            // 创建视频处理任务
            VideoProcessingTask task = videoTaskService.createVideoProcessingTask(camera.getCameraId(), null);

            // 删除当前任务
            videoTaskService.deleteTasksByCameraId(camera.getCameraId(), task.getVTaskId());

            log.info("为摄像头创建视频处理任务: cameraId={}, taskId={}", camera.getCameraId(), task.getVTaskId());
        } catch (Exception e) {
            log.error("为摄像头创建任务失败: cameraId={}", camera.getCameraId(), e);
        }
    }

    /**
     * 实时处理视频任务
     * 直接触发处理指定摄像头的视频任务
     *
     * @param camera 摄像头
     */
    public void processVideoTaskInRealTime(CameraVo camera) {
        try {
            // 检查当前时间是否在分析时间段内
            if (!CameraUtils.isInAnalysisTime(camera)) {
                log.warn("摄像头当前不在分析时间段内: cameraId={}", camera.getCameraId());
                return;
            }

            // 获取摄像头对应的视频处理任务
            VideoProcessingTask task = videoTaskService.getTasksByCameraId(camera.getCameraId());

            cameraService.updateCameraStatus(camera.getCameraId(), CameraStatus.RUNNING);

            SpringUtils.context().publishEvent(new VideoTaskParallelStreamEvent(task, camera));

        } catch (Exception e) {
            log.error("实时处理视频任务异常: cameraId={}", camera.getCameraId(), e);
        }
    }

    /**
     * 使用HTTP请求检测视频流是否可用
     *
     * @param streamUrl 视频流地址
     * @return 检测结果
     */
    private StreamCheckResult checkStreamWithHttp(String streamUrl) {
        StreamCheckResult result = new StreamCheckResult();
        HttpURLConnection connection = null;

        try {
            URL url = new URL(streamUrl);
            connection = (HttpURLConnection) url.openConnection();

            // 设置请求属性
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(10000);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            connection.setRequestProperty("Connection", "close");

            // 获取响应码
            int responseCode = connection.getResponseCode();
            result.setAvailable(responseCode == HttpURLConnection.HTTP_OK || responseCode == HttpURLConnection.HTTP_PARTIAL);

            if (result.isAvailable()) {
                // 检查内容类型
                String contentType = connection.getContentType();
                result.setValidFormat(contentType != null && (contentType.contains("flv") || contentType.contains("video")));

                log.info("HTTP流检测结果: url={}, available={}, validFormat={}", streamUrl, result.isAvailable(), result.isValidFormat());
            }
        } catch (Exception e) {
            log.error("HTTP流检测失败: url={}", streamUrl, e);
            result.setAvailable(false);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }

        return result;
    }

    /**
     * 使用JavaCV FFmpeg检测视频流是否可用且具有稳定帧
     *
     * @param streamUrl 视频流地址
     * @return 检测结果
     */
    private StreamCheckResult checkStreamWithFFmpeg(String streamUrl) {
        StreamCheckResult result = new StreamCheckResult();
        FFmpegFrameGrabber grabber = null;

        try {
            log.info("使用JavaCV FFmpeg检测视频流: url={}", streamUrl);

            // 使用JavaCV的FFmpegFrameGrabber进行流检测
            grabber = new FFmpegFrameGrabber(streamUrl);
            
            // 设置超时和探测参数
            grabber.setOption("rw_timeout", "5000000");      // 5秒读写超时
            grabber.setOption("analyzeduration", "3000000"); // 3秒分析时长
            grabber.setOption("probesize", "8192");          // 探测大小
            grabber.setOption("fflags", "nobuffer+fastseek");
            
            // RTSP特殊处理
            if (streamUrl.startsWith("rtsp://")) {
                grabber.setOption("rtsp_transport", "tcp");
                grabber.setOption("stimeout", "5000000");
            }
            
            // 设置超时时间（3秒）
            grabber.setTimeout(3000000); // 3秒（微秒）
            
            // 启动grabber
            grabber.start();
            
            // 获取流信息
            String format = grabber.getFormat();
            int width = grabber.getImageWidth();
            int height = grabber.getImageHeight();
            double frameRate = grabber.getFrameRate();
            int videoCodec = grabber.getVideoCodec();
            
            log.info("FFmpeg流检测详情: url={}, format={}, 分辨率={}x{}, fps={}, codec={}",
                streamUrl, format, width, height, frameRate, videoCodec);
            
            // 尝试抓取2帧来验证流的稳定性
            boolean hasFrames = false;
            for (int i = 0; i < 2; i++) {
                try {
                    if (grabber.grab() != null) {
                        hasFrames = true;
                    }
                } catch (Exception e) {
                    log.debug("抓取第{}帧失败: {}", i, e.getMessage());
                    break;
                }
            }
            
            // 判断流是否可用
            boolean isAvailable = (width > 0 && height > 0) || hasFrames;
            result.setAvailable(isAvailable);
            
            // 判断格式是否有效
            boolean validFormat = format != null && !format.isEmpty();
            result.setValidFormat(validFormat);
            
            // 判断是否稳定（能否抓取到帧）
            result.setStable(hasFrames);
            
            log.info("JavaCV FFmpeg流检测结果: url={}, available={}, validFormat={}, stable={}",
                streamUrl, result.isAvailable(), result.isValidFormat(), result.isStable());

        } catch (Exception e) {
            log.error("JavaCV FFmpeg流检测失败: url={}", streamUrl, e);
            result.setAvailable(false);
        } finally {
            // 清理资源
            if (grabber != null) {
                try {
                    grabber.stop();
                    grabber.release();
                } catch (Exception e) {
                    log.debug("释放grabber失败: {}", e.getMessage());
                }
            }
        }

        return result;
    }
}

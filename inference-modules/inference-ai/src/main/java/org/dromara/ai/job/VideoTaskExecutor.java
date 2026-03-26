package org.dromara.ai.job;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.enumeration.AccessType;
import org.dromara.ai.enumeration.CameraStatus;
import org.dromara.ai.enumeration.VideoConfigMode;
import org.dromara.ai.event.CameraStreamJobEvent;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.IMinioService;
import org.dromara.ai.service.IVideoProcessingTaskService;
import org.dromara.ai.util.CameraUtils;
import org.dromara.common.core.utils.SpringUtils;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 视频任务作业调度
 *
 * @author zhanggaoxue
 * @since 2025-08-29  11:12:19
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VideoTaskExecutor {
    private final ICameraService cameraService;
    private final IVideoProcessingTaskService videoTaskService;
    private final ApplicationEventPublisher publisher;
    private final IMinioService minioService;

    // 为每个摄像头ID维护一个锁，防止并发处理同一个摄像头
    private final Map<String, Lock> cameraLocks = new ConcurrentHashMap<>();
    private final Map<String, Long> lastRetryTime = new ConcurrentHashMap<>();
    private final List<String> OSS_CONFIG_KEY = List.of("hetu-original", "hetu-processed", "hetu-traceability");

    /**
     * 轮询处理视频任务 - 每10秒执行一次
     * 根据摄像头的配置模式（轮巡或实时 ）和分析时间段来决定是否启动任务
     */
    @Scheduled(fixedRate = 10000)
    public void scheduleVideoTasks() {
        try {
            // 获取所有待分析的视频流摄像头
            Set<String> waitCameraIds = cameraService.getCameraIdsByStatusAndType(CameraStatus.WAIT, List.of(AccessType.VIDEO_STREAM));

            // 获取所有运行中的视频流摄像头
            Set<String> runningCameraIds = cameraService.getCameraIdsByStatusAndType(CameraStatus.RUNNING, List.of(AccessType.VIDEO_STREAM));

            // 处理待分析的摄像头
            for (String cameraId : waitCameraIds) {
                processCamera(cameraId);
            }

            // 检查运行中的摄像头是否仍在分析时间段内
            for (String cameraId : runningCameraIds) {
                checkRunningCamera(cameraId);
            }
        } catch (Exception e) {
            log.error("视频任务调度异常", e);
        }
    }

    /**
     * 处理待分析的摄像头
     *
     * @param cameraId 摄像头ID
     */
    @Transactional(rollbackFor = Exception.class)
    public void processCamera(String cameraId) {
        // 为cameraId加锁，防止定时作业并发处理同一个摄像头
        Lock lock = cameraLocks.computeIfAbsent(cameraId, k -> new ReentrantLock());
        if (!lock.tryLock()) {
            log.warn("摄像头{}正在被处理中，跳过本次调度", cameraId);
            return;
        }

        try {
            // 获取摄像头详细信息
            CameraVo camera = cameraService.getCameraById(cameraId);
            if (camera == null) {
                log.warn("摄像头不存在: cameraId={}", cameraId);
                return;
            }

            // 检查摄像头是否在分析时间段内
            if (!CameraUtils.isInAnalysisTime(camera)) {
                log.debug("摄像头不在分析时间段内: cameraId={}", cameraId);
                return;
            }

            // 处理任务
            if (camera.getConfigMode() == VideoConfigMode.REALTIME || (camera.getConfigMode() == VideoConfigMode.WHEEL_PATROL && CameraUtils.isInAnalysisTime(camera))) {
                // 符合启动条件，直接处理任务
                SpringUtils.context().publishEvent(new CameraStreamJobEvent(camera.getCameraId()));
            }

            log.debug("已启动摄像头任务: cameraId={}, configMode={}", cameraId, camera.getConfigMode());
        } catch (Exception e) {
            log.error("处理视频任务异常: cameraId={}", cameraId, e);
        } finally {
            lock.unlock();
        }
    }

    /**
     * 检查运行中的摄像头是否仍在分析时间段内
     *
     * @param cameraId 摄像头ID
     */
    private void checkRunningCamera(String cameraId) {
        Lock lock = cameraLocks.computeIfAbsent(cameraId, k -> new ReentrantLock());
        if (!lock.tryLock()) {
            log.warn("摄像头{}正在被处理中，跳过本次检查", cameraId);
            return;
        }

        try {
            // 获取摄像头详细信息
            CameraVo camera = cameraService.getCameraById(cameraId);
            if (camera == null) {
                log.warn("摄像头不存在: cameraId={}", cameraId);
                return;
            }

            // 检查摄像头是否仍在分析时间段内
            if (!CameraUtils.isInAnalysisTime(camera)) {
                log.debug("摄像头已不在分析时间段内，将停止任务: cameraId={}", cameraId);
                // 更新摄像头状态为待分析
                cameraService.updateCameraStatus(cameraId, CameraStatus.WAIT);
                // 停止任务
                videoTaskService.deleteTasksByCameraId(cameraId, null);
            }
        } catch (Exception e) {
            log.error("检查运行中摄像头异常: cameraId={}", cameraId, e);
        } finally {
            lock.unlock();
        }
    }

    /**
     * 定时检查并重试处于错误状态的摄像头任务
     * 每30秒执行一次
     */
    @Scheduled(fixedRate = 30000)
    public void retryErrorCameras() {
        try {
            // 获取所有处于错误状态的视频流摄像头
            Set<String> errorCameraIds = cameraService.getCameraIdsByStatusAndType(CameraStatus.ERROR, List.of(AccessType.VIDEO_STREAM));

            for (String cameraId : errorCameraIds) {
                retryCameraTask(cameraId);
            }
        } catch (Exception e) {
            log.error("重试错误摄像头任务异常", e);
        }
    }

    /**
     * 尝试重置单个错误摄像头的状态并重新调度任务
     *
     * @param cameraId 摄像头ID
     */
    @Transactional(rollbackFor = Exception.class)
    public void retryCameraTask(String cameraId) {
        // 检查距离上次重试是否已超过最小间隔(例如30秒)
        Long lastTime = lastRetryTime.get(cameraId);
        long currentTime = System.currentTimeMillis();
        if (lastTime != null && (currentTime - lastTime) < 30000) {
            log.debug("摄像头 {} 重试间隔未到，跳过本次重试", cameraId);
            return;
        }

        // 记录本次重试时间
        lastRetryTime.put(cameraId, currentTime);

        Lock lock = cameraLocks.computeIfAbsent(cameraId, k -> new ReentrantLock());
        if (!lock.tryLock()) {
            log.warn("摄像头 {} 正在被处理中，跳过本次重试", cameraId);
            return;
        }

        try {
            CameraVo camera = cameraService.getCameraById(cameraId);
            if (camera == null) {
                log.warn("摄像头不存在: cameraId={}", cameraId);
                return;
            }

            if (camera.getCameraStatus() != CameraStatus.ERROR) {
                log.warn("摄像头 {} 状态不是错误状态，跳过本次重试", cameraId);
                return;
            }

            // 检查是否超过最大重试次数
            if (camera.getRetryCount() >= camera.getMaxRetryCount()) {
                log.warn("摄像头 {} 已达到最大重试次数 {}，不再重试", cameraId, camera.getMaxRetryCount());
                // 修改为停止
                cameraService.updateCameraStatus(cameraId, CameraStatus.STOPPED);
                return;
            }

            // 判断当前是否处于可分析时间段内
            if (!CameraUtils.isInAnalysisTime(camera)) {
                log.info("摄像头不在分析时间段内，暂不重试: cameraId={}", cameraId);
                return;
            }

            // 增加重试次数
            cameraService.incrementRetryCount(cameraId);

            // 发布事件以触发新任务创建
            publisher.publishEvent(new CameraStreamJobEvent(cameraId));

            log.info("成功重试摄像头任务: cameraId={}, 当前重试次数={}", cameraId, camera.getRetryCount() + 1);

        } catch (Exception e) {
            log.error("重试摄像头任务失败: cameraId={}", cameraId, e);
        } finally {
            lock.unlock();
        }
    }

    @Scheduled(cron = "0 0 3 * * ?")
    public void cleanupExpiredImages() {
        try {
            cameraService.getCameraListByType(AccessType.VIDEO_STREAM).forEach(camera -> {
                if (Objects.isNull(camera.getImageRetentionDays())) {
                    return;
                }
                log.info("清理过期图片: cameraId={}", camera.getCameraId());
                OSS_CONFIG_KEY.forEach(configKey -> {
                    minioService.cleanupExpiredImages(configKey, camera.getCameraId(), camera.getImageRetentionDays());
                });
            });
        } catch (Exception e) {
            log.error("清理过期图片异常", e);
        }
    }

}

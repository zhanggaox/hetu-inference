package org.dromara.ai.job;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.enumeration.AccessType;
import org.dromara.ai.enumeration.CameraStatus;
import org.dromara.ai.service.ICameraService;
import org.dromara.ai.service.IImageProcessingTaskService;
import org.dromara.ai.service.IMinioService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 图片分析任务作业调度
 *
 * @author zhanggaoxue
 * @since 2025-08-19  11:51:28
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImageTaskExecutor {
    private final ICameraService cameraService;
    private final IImageProcessingTaskService imageTaskService;
    private final IMinioService minioService;

    // 为每个任务ID维护一个锁，防止并发处理同一个任务
    private final Map<Long, Lock> taskLocks = new ConcurrentHashMap<>();

    private final List<String> OSS_CONFIG_KEY = List.of("hetu-original", "hetu-processed", "hetu-traceability");

    // 每5秒执行一次
    @Scheduled(fixedRate = 5000)
    public void schedulePendingImageTasks() {
        try {
            // 获取开启分析图片的摄像头列表
            Set<String> enabledCameraIds = cameraService.getCameraIdsByStatusAndType(CameraStatus.RUNNING, Arrays.asList(AccessType.IMAGE, AccessType.MEDIA));

            if (!enabledCameraIds.isEmpty()) {
                List<ImageProcessingTask> pendingTasks = imageTaskService.findPendingTasks(enabledCameraIds.stream().toList(), 20);

                for (ImageProcessingTask task : pendingTasks) {
                    // 为taskId加锁，防止并发处理同一个任务
                    Lock lock = taskLocks.computeIfAbsent(task.getTaskId(), k -> new ReentrantLock());
                    if (!lock.tryLock()) {
                        log.warn("任务{}正在被处理中，跳过本次调度", task.getTaskId());
                        continue;
                    }

                    try {
                        imageTaskService.processTask(task.getTaskId());
                    } catch (Exception e) {
                        log.error("图片任务处理异常: taskId={}", task.getTaskId(), e);
                    } finally {
                        lock.unlock();
                    }
                }
            } else {
                log.debug("没有启用的图片分析摄像头");
            }
        } catch (Exception e) {
            log.error("图片任务调度异常", e);
        }
    }

    // 每分钟执行一次
    @Scheduled(fixedRate = 60000)
    public void retryFailedImageTasks() {
        try {
            imageTaskService.retryFailedTasks();
        } catch (Exception e) {
            log.error("重试图片任务异常", e);
        }
    }

    // 每天凌晨3点执行 (0 0 3 * * ?)
    @Scheduled(cron = "0 0 3 * * ?")
    public void cleanupExpiredImages() {
        try {
            cameraService.getCameraListByType(AccessType.IMAGE).forEach(camera -> {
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

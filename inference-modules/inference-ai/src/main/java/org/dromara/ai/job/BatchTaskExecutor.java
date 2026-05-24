package org.dromara.ai.job;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.BatchStaticTask;
import org.dromara.ai.domain.BatchStaticTaskItem;
import org.dromara.ai.enumeration.AccessType;
import org.dromara.ai.enumeration.BatchTaskStatus;
import org.dromara.ai.enumeration.CameraStatus;
import org.dromara.ai.mapper.BatchStaticTaskItemMapper;
import org.dromara.ai.mapper.BatchStaticTaskMapper;
import org.dromara.ai.service.IBatchStaticAnalysisService;
import org.dromara.ai.service.ICameraService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/**
 * 批量任务作业调度
 *
 * @author zhanggaoxue
 * @since 2025-03-10
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BatchTaskExecutor {

    private final IBatchStaticAnalysisService batchAnalysisService;
    private final BatchStaticTaskMapper batchTaskMapper;
    private final BatchStaticTaskItemMapper batchItemMapper;
    private final ICameraService cameraService;

    private final Map<Long, Lock> taskLocks = new ConcurrentHashMap<>();

    /**
     * 每 10 秒执行一次，处理待处理的批量任务
     */
    @Scheduled(fixedRate = 10000)
    public void schedulePendingBatchTasks() {
        try {

            Set<String> enabledCameraIds = cameraService.getCameraIdsByStatusAndType(CameraStatus.RUNNING, List.of(AccessType.MEDIA));

            if (enabledCameraIds.isEmpty()) {
                log.debug("没有开启分析的摄像头，不执行批量任务");
                return;
            }

            List<BatchStaticTask> pendingTasks = batchTaskMapper.selectList(
                new LambdaQueryWrapper<BatchStaticTask>()
                    .in(BatchStaticTask::getCameraId, enabledCameraIds)
                    .in(BatchStaticTask::getBatchStatus, List.of(BatchTaskStatus.PENDING))
                    .last("limit 10")
            );

            for (BatchStaticTask task : pendingTasks) {
                Lock lock = taskLocks.computeIfAbsent(task.getBatchTaskId(), k -> new ReentrantLock());
                if (!lock.tryLock()) {
                    log.debug("批量任务{}正在被处理中，跳过本次调度", task.getBatchTaskId());
                    continue;
                }

                try {
                    batchAnalysisService.processBatchTask(task.getBatchTaskId());
                } catch (Exception e) {
                    log.error("批量任务处理异常：batchTaskId={}", task.getBatchTaskId(), e);
                } finally {
                    lock.unlock();
                }
            }
        } catch (Exception e) {
            log.error("批量任务调度异常", e);
        }
    }

    /**
     * 每分钟执行一次任务明细状态检查
     */
    @Scheduled(fixedRate = 60000)
    public void checkBatchTaskItemStatus() {
        log.debug("执行批量任务明细状态检查");

        try {
            Set<String> enabledCameraIds = cameraService.getCameraIdsByStatusAndType(CameraStatus.RUNNING, List.of(AccessType.MEDIA));

            if (enabledCameraIds.isEmpty()) {
                log.debug("没有开启分析的摄像头，不执行批量任务");
                return;
            }

            List<BatchStaticTask> processingTasks = batchTaskMapper.selectList(
                new LambdaQueryWrapper<BatchStaticTask>()
                    .in(BatchStaticTask::getCameraId, enabledCameraIds)
                    .in(BatchStaticTask::getBatchStatus, List.of(BatchTaskStatus.PROCESSING))
                    .last("limit 10")
            );

            processingTasks.forEach(task -> {
                try {
                    log.debug("检查批量任务{}状态", task.getBatchTaskId());
                    batchAnalysisService.checkAndUpdateBatchTaskStatus(task.getBatchTaskId());
                } catch (Exception e) {
                    // nothing
                }
            });

        } catch (Exception e) {
            log.warn("批量任务明细状态检查异常", e);
        }
    }

    /**
     * 每5分钟执行一次，检查超时的处理中子项并标记为失败
     */
    @Scheduled(fixedRate = 300000)
    public void checkTimeoutProcessingItems() {
        log.debug("执行超时处理中子项检查");

        try {
            // 查询所有处于 PROCESSING 状态且超过10分钟未更新的子项
            Date timeoutThreshold = new Date(System.currentTimeMillis() - 10 * 60 * 1000); // 10分钟前

            List<BatchStaticTaskItem> timeoutItems = batchItemMapper.selectList(
                new LambdaQueryWrapper<BatchStaticTaskItem>()
                    .eq(BatchStaticTaskItem::getItemStatus, BatchTaskStatus.PROCESSING)
                    .le(BatchStaticTaskItem::getUpdateTime, timeoutThreshold)
                    .last("limit 50")
            );

            if (!timeoutItems.isEmpty()) {
                log.warn("发现 {} 个超时的处理中子项，将标记为失败", timeoutItems.size());

                for (BatchStaticTaskItem item : timeoutItems) {
                    try {
                        item.setItemStatus(BatchTaskStatus.FAILED);
                        item.setErrorMessage("处理超时（超过10分钟未完成）");
                        batchItemMapper.updateById(item);

                        log.warn("子项标记为失败: itemId={}, fileName={}, updateTime={}",
                            item.getItemId(), item.getFileName(), item.getUpdateTime());

                        // 更新父任务状态
                        batchAnalysisService.checkAndUpdateBatchTaskStatus(item.getBatchTaskId());
                    } catch (Exception e) {
                        log.error("标记超时子项失败: itemId={}", item.getItemId(), e);
                    }
                }
            }
        } catch (Exception e) {
            log.error("超时子项检查异常", e);
        }
    }

    /**
     * 每分钟执行一次，重试失败的子任务
     */
    @Scheduled(fixedRate = 60000)
    public void retryFailedBatchTasks() {
        try {
            List<BatchStaticTaskItem> retryItems = batchItemMapper.selectList(
                new LambdaQueryWrapper<BatchStaticTaskItem>()
                    .eq(BatchStaticTaskItem::getItemStatus, BatchTaskStatus.RETRY)
                    .le(BatchStaticTaskItem::getNextRetryTime, new Date())
                    .last("limit 20")
            );

            for (BatchStaticTaskItem item : retryItems) {
                try {
                    batchAnalysisService.processBatchItem(item.getItemId());
                } catch (Exception e) {
                    log.error("批量任务子项重试失败：itemId={}", item.getItemId(), e);
                }
            }
        } catch (Exception e) {
            log.error("批量任务重试异常", e);
        }
    }
}

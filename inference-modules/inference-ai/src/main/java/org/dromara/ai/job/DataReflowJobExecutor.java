package org.dromara.ai.job;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.config.DataReflowProperties;
import org.dromara.ai.domain.DataReflowTask;
import org.dromara.ai.service.IDataReflowTaskService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 数据回流定时任务
 *
 * @author zhanggaoxue
 * @since 2026-04-27
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "train.data-reflow.enabled", havingValue = "true", matchIfMissing = true)
public class DataReflowJobExecutor {

    private final IDataReflowTaskService dataReflowTaskService;
    private final DataReflowProperties reflowProperties;

    /**
     * 每天凌晨6点创建数据回流任务
     */
    @Scheduled(cron = "${train.data-reflow.cron:0 0 6 * * ?}")
    public void createDailyReflowTask() {
        // 检查是否启用数据回流功能
        if (!reflowProperties.isEnabled()) {
            log.debug("数据回流功能已禁用，跳过定时任务执行");
            return;
        }

        log.info("========== 开始执行数据回流定时任务 ==========");

        try {
            // 1. 创建任务
            DataReflowTask task = dataReflowTaskService.createReflowTask();

            // 2. 异步执行任务
            executeTaskAsync(task.getId());

            log.info("数据回流任务创建成功, taskId={}", task.getId());

        } catch (Exception e) {
            log.error("数据回流定时任务执行失败", e);
        }

        log.info("========== 数据回流定时任务执行完毕 ==========");
    }

    /**
     * 每小时检查是否有需要重试的任务
     */
    @Scheduled(cron = "0 0 * * * ?")
    public void checkRetryTasks() {
        // 检查是否启用数据回流功能
        if (!reflowProperties.isEnabled()) {
            log.debug("数据回流功能已禁用，跳过重试任务检查");
            return;
        }

        log.debug("检查需要重试的数据回流任务");

        try {
            // TODO: 查询需要重试的任务并执行
            // List<DataReflowTask> retryTasks = dataReflowTaskService.getRetryTasks();
            // for (DataReflowTask task : retryTasks) {
            //     if (task.getNextRetryTime() != null && task.getNextRetryTime().before(new Date())) {
            //         executeTaskAsync(task.getId());
            //     }
            // }
        } catch (Exception e) {
            log.error("检查重试任务失败", e);
        }
    }

    /**
     * 异步执行任务
     */
    private void executeTaskAsync(Long taskId) {
        new Thread(() -> {
            try {
                dataReflowTaskService.executeReflowTask(taskId);
            } catch (Exception e) {
                log.error("数据回流任务执行失败, taskId={}", taskId, e);
            }
        }, "data-reflow-task-" + taskId).start();
    }
}

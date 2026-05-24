package org.dromara.ai.job;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import infer.Infer;
import infer.InferServiceGrpc;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.PtTestFileResult;
import org.dromara.ai.domain.PtTestTask;
import org.dromara.ai.domain.bo.PtTestTaskBo;
import org.dromara.ai.enumeration.PtTestTaskStatusEnum;
import org.dromara.ai.mapper.PtTestFileResultMapper;
import org.dromara.ai.mapper.PtTestTaskMapper;
import org.springframework.beans.BeanUtils;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.io.File;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/**
 * PT测试任务定时调度器
 * 定期扫描待处理的任务，逐个开启异步执行
 *
 * @author zhanggaoxue
 * @since 2026-04-15
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PtTestTaskExecutor {

    private final PtTestTaskMapper ptTestTaskMapper;
    private final PtTestFileResultMapper ptTestFileResultMapper;
    private final InferServiceGrpc.InferServiceBlockingStub pyTestServiceBlockingStub;

    /**
     * 任务锁，防止同一任务被重复执行
     */
    private final ConcurrentHashMap<Long, Lock> taskLocks = new ConcurrentHashMap<>();

    /**
     * 每3秒扫描一次待处理的PT测试任务
     */
    @Scheduled(fixedRate = 3000)
    public void schedulePendingPtTestTasks() {
        try {
            // 查询所有待处理的任务（PENDING状态）
            LambdaQueryWrapper<PtTestTask> queryWrapper = new LambdaQueryWrapper<>();
            queryWrapper.eq(PtTestTask::getStatus, PtTestTaskStatusEnum.PENDING.getCode())
                .orderByAsc(PtTestTask::getCreateTime)
                .last("LIMIT 10"); // 每次最多处理10个任务

            List<PtTestTask> pendingTasks = ptTestTaskMapper.selectList(queryWrapper);

            if (pendingTasks.isEmpty()) {
                return;
            }

            log.debug("扫描到 {} 个待处理的PT测试任务", pendingTasks.size());

            for (PtTestTask task : pendingTasks) {
                Long taskId = task.getTaskId();

                // 为taskId加锁，防止并发处理同一个任务
                Lock lock = taskLocks.computeIfAbsent(taskId, k -> new ReentrantLock());
                if (!lock.tryLock()) {
                    log.warn("任务 {} 正在被处理中，跳过本次调度", taskId);
                    continue;
                }

                try {
                    // 再次检查状态，防止在获取锁期间状态已被修改
                    PtTestTask currentTask = ptTestTaskMapper.selectById(taskId);
                    if (currentTask == null || !PtTestTaskStatusEnum.PENDING.getCode().equals(currentTask.getStatus())) {
                        log.debug("任务 {} 状态已变更，跳过执行", taskId);
                        continue;
                    }

                    // 异步执行任务
                    executeTaskAsync(taskId);

                } catch (Exception e) {
                    log.error("PT测试任务调度异常: taskId={}", taskId, e);
                } finally {
                    lock.unlock();
                }
            }

        } catch (Exception e) {
            log.error("PT测试任务定时调度异常", e);
        }
    }

    /**
     * 异步执行单个PT测试任务
     *
     * @param taskId 任务ID
     */
    private void executeTaskAsync(Long taskId) {
        // 在新线程中执行，避免阻塞定时任务调度
        Thread workerThread = new Thread(() -> {
            PtTestTask task = null;
            try {
                log.info("【异步线程】开始执行PT测试任务: taskId={}, 线程={}", taskId, Thread.currentThread().getName());

                // 查询任务详情
                task = ptTestTaskMapper.selectById(taskId);
                if (task == null) {
                    log.error("任务不存在: taskId={}", taskId);
                    return;
                }

                // 更新任务状态为处理中
                PtTestTask updateTask = new PtTestTask();
                updateTask.setTaskId(taskId);
                updateTask.setStatus(PtTestTaskStatusEnum.PROCESSING.getCode());
                updateTask.setStartTime(new Date());
                ptTestTaskMapper.updateById(updateTask);

                log.info("【异步线程】任务状态已更新为PROCESSING: taskId={}", taskId);

                // 构建BO对象
                PtTestTaskBo bo = new PtTestTaskBo();
                BeanUtils.copyProperties(task, bo);

                // 验证源目录是否存在
                File sourceDir = new File(bo.getMediaSourcePath());
                if (!sourceDir.exists() || !sourceDir.isDirectory()) {
                    updateTaskStatus(taskId, PtTestTaskStatusEnum.FAILED, "媒体源目录不存在: " + bo.getMediaSourcePath());
                    return;
                }

                // 验证模型文件是否存在
                File modelFile = new File(bo.getModelPath());
                if (!modelFile.exists()) {
                    updateTaskStatus(taskId, PtTestTaskStatusEnum.FAILED, "模型文件不存在: " + bo.getModelPath());
                    return;
                }

                // 准备输出目录
                String outputDir = bo.getOutputDir();
                if (StrUtil.isBlank(outputDir)) {
                    outputDir = bo.getModelPath().replace(".pt", "_test_output");
                }
                FileUtil.mkdir(outputDir);

                // 构建gRPC请求
                Infer.InferRequest.Builder requestBuilder = Infer.InferRequest.newBuilder()
                    .setModelPath(bo.getModelPath())
                    .setSourceDir(bo.getMediaSourcePath())
                    .setOutputDir(outputDir)
                    .setImgsz(bo.getImgsz())
                    .setConf(bo.getConf())
                    .setIou(bo.getIou())
                    .setMaxDet(bo.getMaxDet())
                    .setSave(bo.getSaveResult() != null && bo.getSaveResult() == 1)
                    .setSaveTxt(bo.getSaveTxt() != null && bo.getSaveTxt() == 1)
                    .setStreamMode(bo.getStreamMode() != null && bo.getStreamMode() == 1)
                    .setVerbose(bo.getVerbose() != null && bo.getVerbose() == 1)
                    .setVideoResizeWidth(bo.getVideoResizeWidth() != null ? bo.getVideoResizeWidth() : -1);

                // 解析GPU IDs
                if (StrUtil.isNotBlank(bo.getGpuIds())) {
                    String[] gpuIdArray = bo.getGpuIds().split(",");
                    for (String gpuId : gpuIdArray) {
                        try {
                            requestBuilder.addGpuIds(Integer.parseInt(gpuId.trim()));
                        } catch (NumberFormatException e) {
                            log.warn("无效的GPU ID: {}", gpuId);
                        }
                    }
                }

                Infer.InferRequest request = requestBuilder.build();

                // 调用Python gRPC服务（流式响应）
                log.info("【异步线程】开始调用Python gRPC服务: taskId={}, sourceDir={}", taskId, bo.getMediaSourcePath());

                Iterator<Infer.InferResponse> responseIterator = pyTestServiceBlockingStub.runInfer(request);

                while (responseIterator.hasNext()) {
                    Infer.InferResponse response = responseIterator.next();

                    switch (response.getEventType()) {
                        case PROGRESS:
                            handleProgressResponse(taskId, response);
                            break;
                        case DONE:
                            handleDoneResponse(taskId, response);
                            break;
                        case FATAL:
                            handleFatalResponse(taskId, response);
                            return;
                        default:
                            log.warn("未知的事件类型: {}", response.getEventType());
                    }
                }

                log.info("【异步线程】PT测试任务执行完成: taskId={}", taskId);

            } catch (Exception e) {
                log.error("【异步线程】PT测试任务执行异常: taskId={}", taskId, e);
                updateTaskStatus(taskId, PtTestTaskStatusEnum.FAILED, "任务执行异常: " + e.getMessage());
            }
        }, "PtTestTask-Worker-" + taskId);

        workerThread.setDaemon(false);
        workerThread.start();

        log.info("【主线程】已启动异步工作线程: taskId={}, 线程名={}", taskId, workerThread.getName());
    }

    /**
     * 处理进度响应
     */
    private void handleProgressResponse(Long taskId, Infer.InferResponse response) {
        try {
            // 更新任务进度
            PtTestTask updateTask = new PtTestTask();
            updateTask.setTaskId(taskId);
            updateTask.setProcessedFiles(response.getProcessedFiles());
            updateTask.setTotalFiles(response.getTotalFiles());

            // 计算进度百分比
            if (response.getTotalFiles() > 0) {
                int progress = (int) ((response.getProcessedFiles() * 100.0) / response.getTotalFiles());
                updateTask.setProgress(progress);
            }

            ptTestTaskMapper.updateById(updateTask);

            // 保存文件级结果
            PtTestFileResult fileResult = new PtTestFileResult();
            fileResult.setTaskId(taskId);
            fileResult.setFilePath(response.getFilePath());
            fileResult.setFileName(FileUtil.getName(response.getFilePath()));
            fileResult.setStatus(response.getStatus());
            fileResult.setGpuId(response.getGpuId());
            fileResult.setTotalDetections(response.getTotalDetections());
            fileResult.setElapsedSeconds(response.getElapsedSeconds());
            fileResult.setErrorMessage(response.getErrorMessage());
            fileResult.setProcessTime(new Date());

            ptTestFileResultMapper.insert(fileResult);

            // 更新成功/失败计数
            if ("ok".equals(response.getStatus())) {
                incrementSuccessFiles(taskId);
            } else {
                incrementFailedFiles(taskId);
            }

            log.debug("文件处理完成: taskId={}, filePath={}, status={}, detections={}",
                taskId, response.getFilePath(), response.getStatus(), response.getTotalDetections());

        } catch (Exception e) {
            log.error("处理PROGRESS响应异常: taskId={}", taskId, e);
        }
    }

    /**
     * 处理完成响应
     */
    private void handleDoneResponse(Long taskId, Infer.InferResponse response) {
        try {
            PtTestTask updateTask = new PtTestTask();
            updateTask.setTaskId(taskId);
            updateTask.setStatus(PtTestTaskStatusEnum.COMPLETED.getCode());
            updateTask.setProgress(100);
            updateTask.setOutputDir(response.getOutputDir());
            updateTask.setSummaryJson(response.getSummaryJson());
            updateTask.setEndTime(new Date());

            // 计算总耗时
            PtTestTask task = ptTestTaskMapper.selectById(taskId);
            if (task != null && task.getStartTime() != null) {
                float elapsedSeconds = (System.currentTimeMillis() - task.getStartTime().getTime()) / 1000.0f;
                updateTask.setElapsedSeconds(elapsedSeconds);
            }

            ptTestTaskMapper.updateById(updateTask);

            log.info("任务全部完成: taskId={}, outputDir={}, summary={}",
                taskId, response.getOutputDir(), response.getSummaryJson());

        } catch (Exception e) {
            log.error("处理DONE响应异常: taskId={}", taskId, e);
        }
    }

    /**
     * 处理致命错误响应
     */
    private void handleFatalResponse(Long taskId, Infer.InferResponse response) {
        updateTaskStatus(taskId, PtTestTaskStatusEnum.FAILED, response.getFatalMessage());
        log.error("任务致命错误: taskId={}, message={}", taskId, response.getFatalMessage());
    }

    /**
     * 更新任务状态
     */
    private void updateTaskStatus(Long taskId, PtTestTaskStatusEnum status, String errorMessage) {
        PtTestTask updateTask = new PtTestTask();
        updateTask.setTaskId(taskId);
        updateTask.setStatus(status.getCode());
        updateTask.setErrorMessage(errorMessage);
        updateTask.setEndTime(new Date());
        ptTestTaskMapper.updateById(updateTask);
    }

    /**
     * 增加成功文件计数
     */
    private void incrementSuccessFiles(Long taskId) {
        ptTestTaskMapper.update(null,
            com.baomidou.mybatisplus.core.toolkit.Wrappers.<PtTestTask>lambdaUpdate()
                .eq(PtTestTask::getTaskId, taskId)
                .setSql("success_files = success_files + 1"));
    }

    /**
     * 增加失败文件计数
     */
    private void incrementFailedFiles(Long taskId) {
        ptTestTaskMapper.update(null,
            com.baomidou.mybatisplus.core.toolkit.Wrappers.<PtTestTask>lambdaUpdate()
                .eq(PtTestTask::getTaskId, taskId)
                .setSql("failed_files = failed_files + 1"));
    }
}

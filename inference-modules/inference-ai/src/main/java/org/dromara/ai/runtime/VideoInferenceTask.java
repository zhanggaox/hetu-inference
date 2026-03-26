package org.dromara.ai.runtime;

import lombok.Data;
import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 视频任务容器类
 *
 * @author zhanggaoxue
 * @since 2025-12-22  18:08:35
 */
@Slf4j
@Data
public class VideoInferenceTask {
    private final Long taskId;
    private final String cameraId;
    private volatile boolean running = true;
    private Process grabProcess;
    private final boolean boundToChannel;

    // 执行器
    private ScheduledExecutorService scheduledTaskExecutor;  // 支持定时任务
    private ExecutorService taskExecutor;
    private ExecutorService batchAnalysisExecutor;
    private ExecutorService frameAnalysisExecutor;

    // 队列
    private LinkedBlockingQueue<FrameBytes> aiQueue;
    private LinkedBlockingQueue<BatchAnalysisTask> batchAnalysisQueue;
    private LinkedBlockingQueue<FrameBytes> pushDelayQueue;
    private LinkedBlockingQueue<FrameBytes> pushStreamQueue;
    private LinkedBlockingQueue<FrameBytes> pushWriterQueue;

    // 推流相关
    private Process pushEncoderProcess;
    private Thread pushStreamThread;
    private Thread pushWriterThread;
    private final AtomicBoolean pushStreamActive = new AtomicBoolean(false);
    private final Object pushStreamLock = new Object();

    // 帧号跟踪
    private final AtomicInteger frameIndex = new AtomicInteger(0);
    private final AtomicInteger dynamicTakeEveryN = new AtomicInteger(3);
    private final AtomicInteger lastProcessedFrameNumber = new AtomicInteger(0);
    private final AtomicInteger lastQueuedFrameNumber = new AtomicInteger(0);
    private final AtomicInteger lastPushedFrameNumber = new AtomicInteger(0);
    private final AtomicInteger lastAnalyzedFrameNumber = new AtomicInteger(0);

    // 性能监控
    private final AtomicLong totalPushedFrames = new AtomicLong(0);
    private final AtomicLong totalDroppedFrames = new AtomicLong(0);
    private final AtomicLong lastPushTime = new AtomicLong(System.currentTimeMillis());

    public VideoInferenceTask(Long taskId, String cameraId, boolean boundToChannel, int batchAnalysts) {
        this.taskId = taskId;
        this.cameraId = cameraId;
        this.boundToChannel = boundToChannel;
        this.running = true;

        // 定时任务执行器
        this.scheduledTaskExecutor = Executors.newScheduledThreadPool(2, r -> {
            Thread t = new Thread(r, "ScheduledTask-" + taskId);
            t.setDaemon(true);
            return t;
        });

        // 主任务执行器
        this.taskExecutor = Executors.newFixedThreadPool(8, r -> {
            Thread t = new Thread(r, "VideoTask-" + taskId);
            t.setDaemon(true);
            return t;
        });

        this.batchAnalysisExecutor = Executors.newFixedThreadPool(batchAnalysts, r -> {
            Thread t = new Thread(r, "BatchAnalysis-" + taskId);
            t.setDaemon(true);
            return t;
        });

        this.frameAnalysisExecutor = Executors.newFixedThreadPool(
            Math.max(2, batchAnalysts * 2),
            r -> {
                Thread t = new Thread(r, "FrameAnalysis-" + taskId);
                t.setDaemon(true);
                return t;
            }
        );
    }

    public void stop() {
        log.info("停止任务: taskId={}, cameraId={}, boundToChannel={}", taskId, cameraId, boundToChannel);

        // 首先设置停止标志
        running = false;

        // 停止所有阻塞队列操作
        interruptQueueOperations();

        // 停止推流（如果有）
        if (boundToChannel) {
            safeStopPushStream();
        }

        // 停止抽帧进程
        try {
            if (grabProcess != null) {
                grabProcess.destroyForcibly();
                grabProcess.waitFor(1, TimeUnit.SECONDS);
            }
        } catch (Exception ignored) {
        }

        // 清空所有队列，解除阻塞
        clearAllQueues();

        // 关闭所有线程池
        shutdownExecutor(scheduledTaskExecutor, "定时任务线程池");
        shutdownExecutor(frameAnalysisExecutor, "帧分析线程池");
        shutdownExecutor(batchAnalysisExecutor, "批量分析线程池");
        shutdownExecutor(taskExecutor, "任务线程池");

        log.info("任务已停止: taskId={}", taskId);
    }

    /**
     * 中断所有队列操作
     */
    private void interruptQueueOperations() {
        // 中断所有正在队列上等待的线程
        if (aiQueue != null) {
            synchronized (aiQueue) {
                aiQueue.notifyAll();
            }
        }

        if (pushStreamQueue != null) {
            synchronized (pushStreamQueue) {
                pushStreamQueue.notifyAll();
            }
        }

        if (pushWriterQueue != null) {
            synchronized (pushWriterQueue) {
                pushWriterQueue.notifyAll();
            }
        }

        if (batchAnalysisQueue != null) {
            synchronized (batchAnalysisQueue) {
                batchAnalysisQueue.notifyAll();
            }
        }

        if (pushDelayQueue != null) {
            synchronized (pushDelayQueue) {
                pushDelayQueue.notifyAll();
            }
        }
    }

    /**
     * 清空所有队列
     */
    private void clearAllQueues() {
        if (aiQueue != null) aiQueue.clear();
        if (pushStreamQueue != null) pushStreamQueue.clear();
        if (pushWriterQueue != null) pushWriterQueue.clear();
        if (batchAnalysisQueue != null) batchAnalysisQueue.clear();
        if (pushDelayQueue != null) pushDelayQueue.clear();
    }

    private void shutdownExecutor(ExecutorService executor, String name) {
        if (executor != null && !executor.isShutdown()) {
            try {
                executor.shutdownNow();
                if (!executor.awaitTermination(2, TimeUnit.SECONDS)) {
                    log.warn("{} 关闭超时: taskId={}", name, taskId);
                }
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    // 新增：获取定时任务执行器
    public ScheduledExecutorService getScheduledTaskExecutor() {
        return scheduledTaskExecutor;
    }

    public ExecutorService getTaskExecutor() {
        return taskExecutor;
    }

    /**
     * 是否应该处理当前帧（AI分析抽帧）
     */
    public boolean shouldProcessFrame(int frameNumber) {
        int n = dynamicTakeEveryN.get();
        return frameNumber % Math.max(1, n) == 0;
    }

    /**
     * 安全启动推流
     */
    public boolean safeStartPushStream() {
        if (!boundToChannel) {
            log.error("非推流任务尝试启动推流: taskId={}", taskId);
            return false;
        }

        synchronized (pushStreamLock) {
            if (pushStreamActive.get()) {
                log.warn("推流已在运行，跳过启动: taskId={}", taskId);
                return false;
            }
            pushStreamActive.set(true);
            return true;
        }
    }

    /**
     * 安全停止推流
     */
    public void safeStopPushStream() {
        if (!boundToChannel) {
            return;
        }

        synchronized (pushStreamLock) {
            pushStreamActive.set(false);

            if (pushEncoderProcess != null) {
                try {
                    pushEncoderProcess.destroyForcibly();
                    pushEncoderProcess.waitFor(1, TimeUnit.SECONDS);
                } catch (Exception ignored) {
                }
                pushEncoderProcess = null;
            }

            if (pushStreamThread != null && pushStreamThread.isAlive()) {
                pushStreamThread.interrupt();
                pushStreamThread = null;
            }

            if (pushWriterThread != null && pushWriterThread.isAlive()) {
                pushWriterThread.interrupt();
                pushWriterThread = null;
            }

            if (pushStreamQueue != null) {
                pushStreamQueue.clear();
            }
            if (pushWriterQueue != null) {
                pushWriterQueue.clear();
            }
            log.info("推流已安全停止: taskId={}", taskId);
        }
    }

    public boolean isPushStreamActive() {
        if (!boundToChannel) {
            return false;
        }
        synchronized (pushStreamLock) {
            return pushStreamActive.get();
        }
    }

    /**
     * 推流队列操作
     */
    public boolean offerToPushStream(FrameBytes frame) {
        if (pushStreamQueue == null) return false;
        return pushStreamQueue.offer(frame);
    }

    public FrameBytes pollFromPushStream(long timeout, TimeUnit unit) throws InterruptedException {
        if (pushStreamQueue == null) return null;
        return pushStreamQueue.poll(timeout, unit);
    }

    public int getPushStreamQueueSize() {
        return pushStreamQueue != null ? pushStreamQueue.size() : 0;
    }

    /**
     * 写入器队列操作
     */
    public boolean offerToPushWriter(FrameBytes frame) {
        if (pushWriterQueue == null) return false;
        return pushWriterQueue.offer(frame);
    }

    public FrameBytes pollFromPushWriter(long timeout, TimeUnit unit) throws InterruptedException {
        if (pushWriterQueue == null) return null;
        return pushWriterQueue.poll(timeout, unit);
    }

    public int getPushWriterQueueSize() {
        return pushWriterQueue != null ? pushWriterQueue.size() : 0;
    }

    /**
     * 检查队列是否正常初始化
     */
    public boolean checkQueuesInitialized() {
        boolean allQueuesOk = true;

        if (aiQueue == null) {
            log.error("AI队列未初始化: taskId={}", taskId);
            allQueuesOk = false;
        }

        if (boundToChannel) {
            if (pushWriterQueue == null) {
                log.error("推流写入队列未初始化: taskId={}", taskId);
                allQueuesOk = false;
            }
            if (pushStreamQueue == null) {
                log.error("推流队列未初始化: taskId={}", taskId);
                allQueuesOk = false;
            }
        }

        return allQueuesOk;
    }

    /**
     * 获取队列状态信息
     */
    public String getQueueStatus() {
        return String.format("AI队列=%d, 写入队列=%d, 推流队列=%d",
            aiQueue != null ? aiQueue.size() : -1,
            pushWriterQueue != null ? pushWriterQueue.size() : -1,
            pushStreamQueue != null ? pushStreamQueue.size() : -1);
    }

    /**
     * 检查线程池是否已完全停止
     */
    public boolean isFullyStopped() {
        return (taskExecutor == null || taskExecutor.isTerminated()) &&
            (frameAnalysisExecutor == null || frameAnalysisExecutor.isTerminated()) &&
            (batchAnalysisExecutor == null || batchAnalysisExecutor.isTerminated()) &&
            (scheduledTaskExecutor == null || scheduledTaskExecutor.isTerminated());
    }

    /**
     * 获取活跃线程数
     */
    public int getActiveThreadCount() {
        int count = 0;
        if (taskExecutor != null && !taskExecutor.isTerminated()) {
            count += ((ThreadPoolExecutor) taskExecutor).getActiveCount();
        }
        if (frameAnalysisExecutor != null && !frameAnalysisExecutor.isTerminated()) {
            count += ((ThreadPoolExecutor) frameAnalysisExecutor).getActiveCount();
        }
        if (batchAnalysisExecutor != null && !batchAnalysisExecutor.isTerminated()) {
            count += ((ThreadPoolExecutor) batchAnalysisExecutor).getActiveCount();
        }
        return count;
    }
}

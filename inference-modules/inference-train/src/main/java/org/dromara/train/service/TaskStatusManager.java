package org.dromara.train.service;

import lombok.extern.slf4j.Slf4j;
import org.dromara.train.domain.TaskContext;
import org.dromara.train.domain.dto.VideoFrameProgress;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 任务状态管理器 - 负责维护所有任务的内存状态和进度分发
 */
@Slf4j
@Service
public class TaskStatusManager {

    private final Map<String, TaskContext> taskStore = new ConcurrentHashMap<>();
    
    // 定时清理已完成超过 5 分钟的任务，防止内存泄漏
    private final ScheduledExecutorService cleaner = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "task-cleaner");
        t.setDaemon(true);
        return t;
    });

    public TaskStatusManager() {
        cleaner.scheduleAtFixedRate(this::cleanupExpiredTasks, 1, 1, TimeUnit.MINUTES);
    }

    /**
     * 创建新任务
     */
    public void createTask(String taskId) {
        TaskContext context = new TaskContext(taskId);
        taskStore.put(taskId, context);
        log.info("任务已创建并初始化: {}", taskId);
    }

    /**
     * 更新任务进度（核心方法：缓存 + 推送）
     */
    public void updateProgress(String taskId, VideoFrameProgress progress) {
        TaskContext context = taskStore.get(taskId);
        if (context == null) return;

        context.setLatestProgress(progress);
        context.updateStatus(progress.getStatus());
        context.setUpdateTime(System.currentTimeMillis());

        // 向所有观察者广播消息
        broadcast(context, progress);
    }

    /**
     * 完成任务
     */
    public void completeTask(String taskId) {
        TaskContext context = taskStore.get(taskId);
        if (context != null) {
            context.updateStatus("COMPLETED");
            log.info("任务已在内存中标记为完成: {}", taskId);
        }
    }

    /**
     * 注册观察者（WebSocket 会话）
     */
    public void registerObserver(String taskId, WebSocketSession session) {
        TaskContext context = taskStore.get(taskId);
        if (context != null) {
            // 1. 历史回放：立即发送最新进度
            if (context.getLatestProgress() != null) {
                try {
                    String json = toJson(context.getLatestProgress());
                    session.sendMessage(new TextMessage(json));
                    log.info("为新会话 [{}] 回放任务 [{}] 的最新进度: {}", 
                        session.getId(), taskId, context.getLatestProgress().getStatus());
                } catch (IOException e) {
                    log.error("回放进度失败", e);
                }
            }

            // 2. 加入观察列表（如果任务还没结束）
            if (!"COMPLETED".equals(context.getStatus()) && !"FAILED".equals(context.getStatus())) {
                context.getObservers().add(session);
                log.info("会话 [{}] 已订阅任务 [{}]", session.getId(), taskId);
            }
        }
    }

    /**
     * 移除观察者
     */
    public void removeObserver(String taskId, WebSocketSession session) {
        TaskContext context = taskStore.get(taskId);
        if (context != null) {
            context.getObservers().remove(session);
        }
    }

    /**
     * 广播消息给所有观察者
     */
    private void broadcast(TaskContext context, VideoFrameProgress progress) {
        String json = toJson(progress);
        context.getObservers().forEach(session -> {
            if (session.isOpen()) {
                try {
                    session.sendMessage(new TextMessage(json));
                } catch (IOException e) {
                    log.warn("向会话 [{}] 推送进度失败: {}", session.getId(), e.getMessage());
                }
            }
        });
    }

    private String toJson(VideoFrameProgress progress) {
        // 这里复用你之前的逻辑，或者使用 Jackson 序列化
        return String.format(
            "{\"taskId\":\"%s\",\"status\":\"%s\",\"progressPercent\":%.2f,\"message\":\"%s\",\"currentFrameCount\":%d}",
            progress.getTaskId(), progress.getStatus(), progress.getProgressPercent(),
            progress.getMessage() != null ? progress.getMessage() : "",
            progress.getCurrentFrameCount() != null ? progress.getCurrentFrameCount() : 0
        );
    }

    /**
     * 清理过期任务
     */
    private void cleanupExpiredTasks() {
        long now = System.currentTimeMillis();
        long expireTime = 5 * 60 * 1000; // 5分钟
        taskStore.entrySet().removeIf(entry -> {
            TaskContext ctx = entry.getValue();
            boolean expired = "COMPLETED".equals(ctx.getStatus()) || "FAILED".equals(ctx.getStatus());
            return expired && (now - ctx.getUpdateTime() > expireTime);
        });
    }
}

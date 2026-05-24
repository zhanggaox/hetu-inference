package org.dromara.train.domain;

import lombok.Data;
import org.dromara.train.domain.dto.VideoFrameProgress;
import org.springframework.web.socket.WebSocketSession;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 任务上下文 - 用于在内存中维护任务的实时状态
 */
@Data
public class TaskContext {
    private String taskId;
    private String status; // PENDING, PROCESSING, COMPLETED, FAILED
    private VideoFrameProgress latestProgress;
    // 使用线程安全的列表存储所有正在监听该任务的 WebSocket 会话
    private List<WebSocketSession> observers = new CopyOnWriteArrayList<>();
    private long createTime;
    private long updateTime;

    public TaskContext(String taskId) {
        this.taskId = taskId;
        this.status = "PENDING";
        this.createTime = System.currentTimeMillis();
        this.updateTime = System.currentTimeMillis();
    }

    public void updateStatus(String status) {
        this.status = status;
        this.updateTime = System.currentTimeMillis();
    }
}

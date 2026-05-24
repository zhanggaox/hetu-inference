package org.dromara.train.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.socket.WebSocketSession;

/**
 * 进度跟踪服务 - 作为 TaskStatusManager 和 WebSocketHandler 之间的桥梁
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProgressTrackerService {

    private final TaskStatusManager taskStatusManager;

    /**
     * 注册任务会话（委托给状态管理器）
     */
    public void registerTask(String taskId, WebSocketSession session) {
        taskStatusManager.registerObserver(taskId, session);
    }

    /**
     * 移除任务会话
     */
    public void removeTask(String taskId, WebSocketSession session) {
        taskStatusManager.removeObserver(taskId, session);
        log.info("会话 [{}] 已从任务 [{}] 取消订阅", session.getId(), taskId);
    }

    /**
     * 清理会话关联的所有任务
     */
    public void cleanupSession(WebSocketSession session) {
        // 实际项目中如果需要遍历所有任务清理，可以在这里实现
        // 目前主要依赖 removeTask 进行精准清理
    }
}

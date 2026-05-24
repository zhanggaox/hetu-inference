package org.dromara.train.websocket;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.train.service.ProgressTrackerService;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

/**
 * 视频抽帧WebSocket处理器
 *
 * @author hetu
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VideoFrameWebSocketHandler extends TextWebSocketHandler {

    private final ProgressTrackerService progressTrackerService;

    /**
     * WebSocket连接建立后调用
     */
    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        log.info("WebSocket连接建立: {}", session.getId());
    }

    /**
     * 接收到客户端消息
     */
    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String payload = message.getPayload();
        log.info("收到WebSocket消息: {}, Session: {}", payload, session.getId());
        
        // 客户端发送taskId进行注册
        // 格式: {"action": "register", "taskId": "xxx"}
        if (payload.contains("\"register\"")) {
            String taskId = extractTaskId(payload);
            if (taskId != null) {
                progressTrackerService.registerTask(taskId, session);
                log.info("任务 {} 已注册到会话 {}", taskId, session.getId());
            }
        }
    }

    /**
     * WebSocket连接关闭后调用
     */
    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        log.info("WebSocket连接关闭: {}, 状态: {}", session.getId(), status);
        // 清理所有与该会话关联的任务
        progressTrackerService.cleanupSession(session);
    }

    /**
     * WebSocket传输错误
     */
    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) throws Exception {
        log.error("WebSocket传输错误: {}", session.getId(), exception);
        progressTrackerService.cleanupSession(session);
    }

    /**
     * 从消息中提取taskId
     */
    private String extractTaskId(String message) {
        try {
            int start = message.indexOf("\"taskId\":\"") + 10;
            int end = message.indexOf("\"", start);
            if (start > 9 && end > start) {
                return message.substring(start, end);
            }
        } catch (Exception e) {
            log.error("提取taskId失败", e);
        }
        return null;
    }
}

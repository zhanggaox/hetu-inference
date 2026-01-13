package org.dromara.ai.runtime;

import lombok.Data;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * 帧状态跟踪
 *
 * @author zhanggaoxue
 * @since 2025-12-22  19:31:02
 */
@Data
public class FrameState {
    private final String frameKey;
    private final int totalScenes;
    private final AtomicInteger completedScenes = new AtomicInteger(0);

    public FrameState(String frameKey, int totalScenes) {
        this.frameKey = frameKey;
        this.totalScenes = totalScenes;
    }

    public void sceneCompleted() {
        completedScenes.incrementAndGet();
    }

    public boolean isCompleted() {
        return completedScenes.get() >= totalScenes;
    }
}

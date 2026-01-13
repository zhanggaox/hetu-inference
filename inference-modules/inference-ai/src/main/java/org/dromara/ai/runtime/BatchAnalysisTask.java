package org.dromara.ai.runtime;

import lombok.Data;
import org.dromara.ai.domain.vo.CameraVo;

import java.util.List;

/**
 * 批量分析任务
 *
 * @author zhanggaoxue
 * @since 2025-12-22  18:08:06
 */
@Data
public class BatchAnalysisTask {
    private final int startFrameIndex;
    private final List<FrameBytes> frames;
    private final CameraVo camera;
    private final long taskId;

    public BatchAnalysisTask(int startFrameIndex, List<FrameBytes> frames, CameraVo camera, long taskId) {
        this.startFrameIndex = startFrameIndex;
        this.frames = frames;
        this.camera = camera;
        this.taskId = taskId;
    }
}

package org.dromara.ai.runtime;

import lombok.Data;
import org.dromara.ai.domain.vo.AnalysisResultVo;

/**
 * 帧结果封装 - 优化版本
 *
 * @author zhanggaoxue
 * @since 2025-12-22  19:33:14
 */
@Data
public class FrameResult {
    private final AnalysisResultVo analysisResult;
    private final FrameBytes frameBytes;
    
    public FrameResult(AnalysisResultVo analysisResult, FrameBytes frameBytes) {
        this.analysisResult = analysisResult;
        this.frameBytes = frameBytes;
    }
}

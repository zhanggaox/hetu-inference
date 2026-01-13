package org.dromara.ai.runtime;

import lombok.Data;
import org.dromara.ai.domain.vo.AnalysisResultVo;

/**
 * 场景结果封装 - 优化版本
 *
 * @author zhanggaoxue
 * @since 2025-12-22  19:31:27
 */
@Data
public class SceneResult {
    private final Long sceneId;
    private final AnalysisResultVo analysisResultVo;
    
    public SceneResult(Long sceneId, AnalysisResultVo analysisResultVo) {
        this.sceneId = sceneId;
        this.analysisResultVo = analysisResultVo;
    }
}

package org.dromara.ai.domain.vo;

import lombok.Builder;
import lombok.Data;

/**
 * EngineInfoVo
 *
 * @author zhanggaoxue
 * @since 2025-10-23  15:05:00
 */
@Data
@Builder
public class EngineInfoVo {
    /**
     * 引擎 Id
     */
    private String engineId;

    /**
     * 引擎名称
     */
    private String engineName;

    /**
     * 是否支持 Llm
     */
    private Boolean supportLlm;
}

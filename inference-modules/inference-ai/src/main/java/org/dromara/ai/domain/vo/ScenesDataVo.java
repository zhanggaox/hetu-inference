package org.dromara.ai.domain.vo;

import lombok.Builder;
import lombok.Data;

/**
 * ScenesDataVo
 *
 * @author zhanggaoxue
 * @since 2025-09-19  10:33:41
 */
@Data
@Builder
public class ScenesDataVo {

    /**
     * 场景ID
     */
    private Long sceneId;

    /**
     * 场景名称
     */
    private String sceneName;
}

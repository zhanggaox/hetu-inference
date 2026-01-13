package org.dromara.ai.domain.vo;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 查询所有可用场景
 *
 * @author zhanggaoxue
 * @since 2025-07-11  14:17:14
 */
@Data
@Builder
public class QueryAllScenesVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private String engineId;

    /**
     * 场景列表
     */
    private List<ScenesDataVo> scenes;
}

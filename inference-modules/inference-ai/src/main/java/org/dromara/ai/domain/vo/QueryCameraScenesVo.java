package org.dromara.ai.domain.vo;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 设备绑定的能力集
 *
 * @author zhanggaoxue
 * @since 2025-07-11  14:17:14
 */
@Data
@Builder
public class QueryCameraScenesVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 摄像头ID
     */
    private String cameraId;

    /**
     * 场景列表
     */
    private List<ScenesDataVo> scenes;
}


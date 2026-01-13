package org.dromara.ai.domain.bo;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;

/**
 * CameraBatchConfigSceneBo
 *
 * @author zhanggaoxue
 * @since 2025-10-24  10:39:17
 */
@Data
public class CameraBatchConfigSceneBo {
    /**
     * 摄像头 id 列表
     */
    private List<String> cameraIdList;

    /**
     * 场景业务 id 列表
     */
    private List<Long> sceneIdList;
}

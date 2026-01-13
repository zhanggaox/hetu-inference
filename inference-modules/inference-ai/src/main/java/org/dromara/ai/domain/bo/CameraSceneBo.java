package org.dromara.ai.domain.bo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.CameraScene;

import java.io.Serial;
import java.io.Serializable;

/**
 * 摄像头场景配置业务对象
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@Data
@AutoMapper(target = CameraScene.class, reverseConvertGenerate = false)
public class CameraSceneBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
    private Long csId;

    /**
     * 摄像头ID
     */
    private String cameraId;

    /**
     * 场景ID
     */
    private Long sceneId;
}

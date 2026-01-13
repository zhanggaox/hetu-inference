package org.dromara.ai.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.CameraScene;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 摄像头场景配置视图对象
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@Data
@AutoMapper(target = CameraScene.class)
public class CameraSceneVo implements Serializable {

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

    /**
     * 创建者
     */
    private Long createBy;

    /**
     * 创建时间
     */
    private Date createTime;

    /**
     * 更新者
     */
    private Long updateBy;

    /**
     * 更新时间
     */
    private Date updateTime;

    /**
     * 场景名称
     */
    private String sceneName;
}

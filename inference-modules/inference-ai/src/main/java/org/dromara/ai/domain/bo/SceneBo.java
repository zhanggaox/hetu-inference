package org.dromara.ai.domain.bo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.Scene;
import org.dromara.ai.enumeration.AnalyzeType;
import org.dromara.ai.enumeration.SceneStatus;
import org.dromara.ai.enumeration.SceneType;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 场景业务对象
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@Data
@AutoMapper(target = Scene.class, reverseConvertGenerate = false)
public class SceneBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 场景ID
     */
    private Long sceneId;

    /**
     * 场景编码
     */
    private String code;

    /**
     * 场景名称
     */
    private String name;

    /**
     * 场景描述
     */
    private String description;

    /**
     * 绑定设备数
     */
    private Integer bindCameraCount;

    /**
     * 状态（0停用 1启用）
     */
    private SceneStatus status;

    /**
     * 场景类型（0服务创建 1插件创建）
     */
    private SceneType sceneType;

    /**
     * 插件代码
     */
    private String pluginCode;
    
    /**
     * 能力ID列表
     */
    private List<Long> abilityIds;
}
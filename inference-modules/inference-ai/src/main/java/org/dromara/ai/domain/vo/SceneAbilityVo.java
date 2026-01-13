package org.dromara.ai.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.SceneAbility;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 场景-能力关联视图对象
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@Data
@AutoMapper(target = SceneAbility.class)
public class SceneAbilityVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
    private Long saId;

    /**
     * 场景ID
     */
    private Long sceneId;

    /**
     * 能力ID
     */
    private Long abilityId;

    /**
     * 创建者
     */
    private Long createBy;

    /**
     * 创建时间
     */
    private Date createTime;
}

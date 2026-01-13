package org.dromara.ai.domain.bo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.SceneAbility;

import java.io.Serial;
import java.io.Serializable;

/**
 * 场景-能力关联业务对象
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@Data
@AutoMapper(target = SceneAbility.class, reverseConvertGenerate = false)
public class SceneAbilityBo implements Serializable {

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
}

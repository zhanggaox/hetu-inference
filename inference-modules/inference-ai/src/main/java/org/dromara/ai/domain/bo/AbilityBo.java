package org.dromara.ai.domain.bo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.Ability;
import org.dromara.ai.enumeration.AbilityStatus;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 能力管理业务对象
 *
 * @author zhanggaoxue
 * @since 2025-09-10 10:48:19
 */
@Data
@AutoMapper(target = Ability.class, reverseConvertGenerate = false)
public class AbilityBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 能力ID
     */
    private Long abilityId;

    /**
     * 能力编码
     */
    private String code;

    /**
     * 能力名称
     */
    private String name;

    /**
     * 绘制颜色
     */
    private String rgb;

    /**
     * 能力描述
     */
    private String description;

    /**
     * 状态（0停用 1启用）
     */
    private AbilityStatus status;

    /**
     * 关联的服务ID列表
     */
    private List<Long> serverIds;
}

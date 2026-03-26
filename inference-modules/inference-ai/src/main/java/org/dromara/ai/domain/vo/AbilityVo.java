package org.dromara.ai.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.Ability;
import org.dromara.ai.enumeration.AbilityStatus;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 能力视图对象
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@AutoMapper(target = Ability.class)
public class AbilityVo implements Serializable {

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
     * 关联的服务ID列表
     */
    private List<Long> serverIds;
}

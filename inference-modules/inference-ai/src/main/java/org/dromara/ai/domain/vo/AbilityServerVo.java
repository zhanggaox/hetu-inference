package org.dromara.ai.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.AbilityServer;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 能力-服务关联视图对象
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@AutoMapper(target = AbilityServer.class)
public class AbilityServerVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
    private Long asId;

    /**
     * 能力ID
     */
    private Long abilityId;

    /**
     * 服务ID
     */
    private Long serverId;

    /**
     * 创建者
     */
    private Long createBy;

    /**
     * 创建时间
     */
    private Date createTime;
}

package org.dromara.ai.domain.bo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.AbilityServer;

import java.io.Serial;
import java.io.Serializable;

/**
 * 能力-服务关联业务对象
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@AutoMapper(target = AbilityServer.class, reverseConvertGenerate = false)
public class AbilityServerBo implements Serializable {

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
}

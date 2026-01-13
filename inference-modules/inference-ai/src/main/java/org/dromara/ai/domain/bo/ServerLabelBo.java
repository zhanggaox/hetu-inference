package org.dromara.ai.domain.bo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.ServerLabel;

import java.io.Serial;
import java.io.Serializable;

/**
 * 服务标签关系业务对象
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@AutoMapper(target = ServerLabel.class, reverseConvertGenerate = false)
public class ServerLabelBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 服务ID
     */
    private Long serverId;

    /**
     * 标签ID
     */
    private Long labelId;

    /**
     * 备注
     */
    private String remark;
}

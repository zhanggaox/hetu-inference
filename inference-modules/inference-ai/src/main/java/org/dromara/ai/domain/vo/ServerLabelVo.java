package org.dromara.ai.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.ServerLabel;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 服务-标签关联视图对象
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@AutoMapper(target = ServerLabel.class)
public class ServerLabelVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
    private Long slId;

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

    /**
     * 创建者
     */
    private Long createBy;

    /**
     * 创建时间
     */
    private Date createTime;
}

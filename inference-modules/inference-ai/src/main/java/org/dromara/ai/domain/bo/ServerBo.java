package org.dromara.ai.domain.bo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.Server;
import org.dromara.ai.enumeration.ServerStatus;
import org.dromara.ai.enumeration.ServerType;
import org.dromara.ai.util.StrToListUtils;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 服务业务对象
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@AutoMapper(target = Server.class, reverseConvertGenerate = false)
public class ServerBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 服务ID
     */
    private Long serverId;

    /**
     * 服务代码
     */
    private String code;

    /**
     * 服务名称
     */
    private String name;

    /**
     * 绘制颜色
     */
    private String rgb;

    /**
     * 服务类型
     */
    private ServerType type;

    /**
     * 子服务列表（复合类型时，该值必填）
     */
    private String childList;

    private List<Long> childListObj;

    /**
     * 服务描述
     */
    private String description;

    /**
     * 状态（false停用 true启用）
     */
    private ServerStatus status;

    /**
     * 标签ID
     */
    private Long labelId;

    public void setChildListObj(List<Long> childListObj) {
        this.childListObj = childListObj;

        this.childList = StrToListUtils.parseLongListToStr(childListObj);
    }
}

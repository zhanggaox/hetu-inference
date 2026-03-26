package org.dromara.ai.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.Server;
import org.dromara.ai.enumeration.ServerStatus;
import org.dromara.ai.enumeration.ServerType;
import org.dromara.ai.util.StrToListUtils;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * 服务视图对象
 *
 * @author zhanggaoxue
 * @since 2025-09-10
 */
@Data
@AutoMapper(target = Server.class)
public class ServerVo implements Serializable {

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
     * JSON格式字符串，例如: "[1, 2, 3]"
     */
    private String childList;

    /**
     * 服务描述
     */
    private String description;

    /**
     * 状态（false停用 true启用）
     */
    private ServerStatus status;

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
     *  标签ID
     */
    private Long labelId;

    /**
     * 使用模型列表
     */
    private List<String> modelNameList;


    public List<Long> getChildToList() {
        return StrToListUtils.parseStrToLongList(childList);
    }
}

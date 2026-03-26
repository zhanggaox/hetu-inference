package org.dromara.visionagent.domain.bo;

import lombok.Data;

/**
 * 任务列表查询条件
 *
 * @author zhanggaoxue
 * @since 2026-03-05
 */
@Data
public class TaskQueryBo {

    /**
     * 按业务ID筛选
     */
    private String businessId;

    /**
     * 按任务状态筛选
     */
    private Integer taskStatus;

    /**
     * 按检测类型筛选
     */
    private Integer detectType;

    /**
     * 按调用方类型筛选
     */
    private String callerType;

    /**
     * 按任务来源筛选
     */
    private String taskSource;
}

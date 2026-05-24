package org.dromara.ai.domain.bo;

import lombok.Data;
import org.dromara.ai.enumeration.BatchTaskStatus;

import java.io.Serial;
import java.io.Serializable;

/**
 * 批量静态分析任务查询对象
 *
 * @author zhanggaoxue
 * @since 2025-03-10
 */
@Data
public class BatchStaticTaskBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 任务名称（模糊查询）
     */
    private String taskName;

    /**
     * 摄像头ID
     */
    private String cameraId;

    /**
     * 任务状态
     */
    private BatchTaskStatus batchStatus;

    /**
     * 开始时间
     */
    private String startTime;

    /**
     * 结束时间
     */
    private String endTime;
}

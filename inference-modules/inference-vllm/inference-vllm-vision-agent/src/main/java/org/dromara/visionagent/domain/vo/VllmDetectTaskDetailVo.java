package org.dromara.visionagent.domain.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 任务详情 VO（包含主任务和所有明细）
 *
 * @author zhanggaoxue
 * @since 2026-03-05
 */
@Data
public class VllmDetectTaskDetailVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主任务信息
     */
    private VllmDetectTaskVo task;

    /**
     * 任务明细列表
     */
    private List<VllmDetectTaskLineVo> lines;

    /**
     * 总图片数量
     */
    private Integer totalCount;

    /**
     * 已完成数量
     */
    private Integer completedCount;

    /**
     * 失败数量
     */
    private Integer errorCount;

    /**
     * 成功率（百分比）
     */
    private Double successRate;

}

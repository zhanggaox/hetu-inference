package org.dromara.ai.domain.vo;

import lombok.Builder;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 批量静态分析响应
 *
 * @author zhanggaoxue
 * @since 2025-03-10
 */
@Data
@Builder
public class BatchStaticAnalysisVo implements Serializable {
    
    @Serial
    private static final long serialVersionUID = 1L;
    
    /**
     * 批量任务 ID
     */
    private Long batchTaskId;
    
    /**
     * 任务名称
     */
    private String taskName;
    
    /**
     * 文件总数
     */
    private Integer fileCount;
    
    /**
     * 消息
     */
    private String message;
}

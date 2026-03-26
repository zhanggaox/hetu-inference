package org.dromara.ai.domain.bo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 批量静态分析请求参数
 *
 * @author zhanggaoxue
 * @since 2025-03-10
 */
@Data
public class BatchStaticAnalysisBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 任务名称
     */
    private String taskName;

    /**
     * 摄像头配置
     */
    @NotNull(message = "摄像头配置不能为空")
    private CameraBo cameraBo;

    /**
     * ZIP 压缩包 URL
     */
    @NotBlank(message = "ZIP 压缩包 URL 不能为空")
    private String zipFileUrl;
}

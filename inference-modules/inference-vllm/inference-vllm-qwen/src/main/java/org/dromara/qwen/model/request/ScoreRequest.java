package org.dromara.qwen.model.request;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Score 请求
 *
 * @author zhanggaoxue
 * @since 2026-02-03
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ScoreRequest {

    /**
     * 模型名称（必填）
     */
    private String model;

    /**
     * 文本1：查询或查询列表
     */
    private Object text1;

    /**
     * 文本2：候选列表
     */
    private Object text2;

    /**
     * 编码格式（可选）
     */
    private String encodingFormat;
}

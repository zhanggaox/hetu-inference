package org.dromara.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * OnnxProperties
 *
 * @author zhanggaoxue
 * @since 2026-01-14  15:56:52
 */
@Data
@Component
@ConfigurationProperties(prefix = "algorithm.onnx")
public class OnnxProperties {
    /**
     * 执行提供程序优先级列表
     */
    private List<String> epPreference;

    /**
     * 推理警告阈值（毫秒）
     */
    private long inferenceWarnThresholdMs = 100L;
}

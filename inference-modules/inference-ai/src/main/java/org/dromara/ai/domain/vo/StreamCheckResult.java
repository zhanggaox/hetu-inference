package org.dromara.ai.domain.vo;

import lombok.Data;

/**
 * 视频流检测结果类
 *
 * @author zhanggaoxue
 * @since 2025-09-15  19:05:11
 */
@Data
public class StreamCheckResult {
    boolean available = false;    // 流是否可用
    boolean validFormat = false;  // 格式是否有效
    boolean stable = false;       // 是否稳定
    double dataRate = 0.0;        // 数据传输速率(bytes/s)

}

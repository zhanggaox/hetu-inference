package org.dromara.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 数据回流配置
 *
 * @author zhanggaoxue
 * @since 2026-04-27
 */
@Data
@Component
@ConfigurationProperties(prefix = "train.data-reflow")
public class DataReflowProperties {

    /**
     * 基础保存路径
     */
    private String basePath = "/aidata/result";

    /**
     * 定时任务cron表达式（默认每天凌晨6点）
     */
    private String cron = "0 0 6 * * ?";

    /**
     * 是否启用定时任务
     */
    private boolean enabled = false;

    /**
     * 图片下载超时时间（秒）
     */
    private int downloadTimeout = 30;

    /**
     * 并发线程数
     */
    private int threadPoolSize = 4;

    /**
     * 失败重试次数
     */
    private int maxRetryCount = 3;

    /**
     * 重试间隔（分钟）
     */
    private int retryIntervalMinutes = 30;
}

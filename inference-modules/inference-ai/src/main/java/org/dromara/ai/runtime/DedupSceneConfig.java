package org.dromara.ai.runtime;

import lombok.Data;

/**
 * 告警去重场景级配置（运行时对象）
 * 
 * @author zhanggaoxue
 * @since 2026-04-24
 */
@Data
public class DedupSceneConfig {
    
    /**
     * 是否启用trackId级别去重
     */
    private boolean enabled = true;
    
    /**
     * 已告警trackId记忆时长(ms)
     */
    private long expireMs = 1800000L;
    
    /**
     * 并发保护窗口(ms)
     */
    private long pendingExpireMs = 5000L;
    
    /**
     * 每任务最大记录数
     */
    private int maxEntries = 5000;
    
    /**
     * Tracker类型: bytetrack | sort
     */
    private String trackerType = "bytetrack";
    
    /**
     * Tracker IoU阈值
     */
    private double trackerIouThreshold = 0.30;
    
    /**
     * Tracker最大丢失帧数
     */
    private int trackerMaxLostFrames = 60;
    
    /**
     * Tracker高置信度阈值
     */
    private double trackerHighConf = 0.50;
    
    /**
     * Tracker低置信度阈值
     */
    private double trackerLowConf = 0.10;
    
    /**
     * 验证并修正配置范围
     */
    public void validateAndClamp() {
        if (expireMs < 0) expireMs = 0;
        if (pendingExpireMs < 0) pendingExpireMs = 0;
        if (maxEntries < 100) maxEntries = 100;
        
        if (trackerIouThreshold < 0.01) trackerIouThreshold = 0.01;
        if (trackerIouThreshold > 0.95) trackerIouThreshold = 0.95;
        if (trackerMaxLostFrames < 1) trackerMaxLostFrames = 1;
        if (trackerHighConf < 0.0) trackerHighConf = 0.0;
        if (trackerHighConf > 1.0) trackerHighConf = 1.0;
        if (trackerLowConf < 0.0) trackerLowConf = 0.0;
        if (trackerLowConf > 1.0) trackerLowConf = 1.0;
        
        if (trackerType == null || trackerType.trim().isEmpty()) {
            trackerType = "bytetrack";
        }
    }
}

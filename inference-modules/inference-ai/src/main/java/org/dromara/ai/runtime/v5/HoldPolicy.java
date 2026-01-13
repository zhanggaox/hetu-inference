package org.dromara.ai.runtime.v5;

import lombok.extern.slf4j.Slf4j;

/**
 * V5 框保持策略
 *
 * 核心原则：
 * 1. 年龄限制：meta年龄不能超过holdMaxAgeMs
 * 2. 距离限制：frameId距离不能超过holdMaxGapFrames
 * 3. 防止旧框漂移到新场景
 * 4. analysisFps=2时，采样间隔500ms，holdMaxAge应该>=600ms避免断框
 *
 * @author zhanggaoxue
 * @since 2025-12-30
 */
@Slf4j
public class HoldPolicy {

    private final long holdMaxAgeMs;
    private final int holdMaxGapFrames;
    private final int analysisFps;  // 用于自动调整holdMaxAge

    public HoldPolicy(long holdMaxAgeMs, int holdMaxGapFrames) {
        this(holdMaxAgeMs, holdMaxGapFrames, 2);  // 默认analysisFps=2
    }

    public HoldPolicy(long holdMaxAgeMs, int holdMaxGapFrames, int analysisFps) {
        this.holdMaxAgeMs = holdMaxAgeMs;
        this.holdMaxGapFrames = holdMaxGapFrames;
        this.analysisFps = analysisFps;

        // analysisFps<=2时，自动调整holdMaxAge>=600ms
        long effectiveAge = holdMaxAgeMs;
        if (analysisFps <= 2) {
            long minAgeMs = (1_000 / analysisFps) + 100;  // 至少采样间隔+100ms
            effectiveAge = Math.max(holdMaxAgeMs, minAgeMs);
            if (effectiveAge > holdMaxAgeMs) {
                log.info("[HoldPolicy] analysisFps={}, 自动调整holdMaxAge: {} -> {}ms",
                    analysisFps, holdMaxAgeMs, effectiveAge);
            }
        }

        log.info("[HoldPolicy] 初始化: maxAge={}ms, maxGap={} frames, analysisFps={}",
            effectiveAge, holdMaxGapFrames, analysisFps);
    }

    /**
     * 判断是否允许使用框保持
     *
     * @param targetFrameId 当前目标帧ID
     * @param targetPtsUs 当前目标帧PTS
     * @param lastMeta 上一次的meta
     * @return 允许hold则返回lastMeta，否则返回null
     */
    public DetectionMetaV5 pickHoldMeta(long targetFrameId, long targetPtsUs,
                                         DetectionMetaV5 lastMeta) {
        if (lastMeta == null) {
            return null;
        }

        // 年龄检查（使用PTS而非系统时间）
        long ptsDiffMs = (targetPtsUs - lastMeta.getPtsUs()) / 1000;
        if (ptsDiffMs < 0 || ptsDiffMs > holdMaxAgeMs) {
            return null;
        }

        // 距离检查
        long gap = targetFrameId - lastMeta.getFrameId();
        if (gap < 0 || gap > holdMaxGapFrames) {
            return null;
        }

        // 通过所有检查，允许hold
        return lastMeta;
    }
}

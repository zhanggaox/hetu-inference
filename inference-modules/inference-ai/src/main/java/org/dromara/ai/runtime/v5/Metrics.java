package org.dromara.ai.runtime.v5;

import lombok.extern.slf4j.Slf4j;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.List;
import java.util.ArrayList;
import java.util.Collections;

/**
 * V5 性能指标统计
 *
 * 使用简单的百分位统计（基于滑动窗口）
 *
 * @author zhanggaoxue
 * @since 2025-12-30
 */
@Slf4j
public class Metrics {

    // 解码
    private final AtomicLong decodeCount = new AtomicLong(0);
    private final AtomicLong dropDecode = new AtomicLong(0);

    // AI推理
    private final PercentileMetric inferMs = new PercentileMetric(1000);
    private final PercentileMetric aiQueueWaitMs = new PercentileMetric(1000);
    private final AtomicLong dropAi = new AtomicLong(0);
    // 添加超时和错误计数
    private final AtomicLong aiTimeout = new AtomicLong(0);
    private final AtomicLong aiError = new AtomicLong(0);
    private final AtomicLong aiNoResult = new AtomicLong(0);

    // Meta
    private final AtomicLong metaStored = new AtomicLong(0);
    private final AtomicLong metaHit = new AtomicLong(0);
    private final AtomicLong metaHold = new AtomicLong(0);
    private final AtomicLong metaMiss = new AtomicLong(0);

    // 推流
    private final PercentileMetric recordMs = new PercentileMetric(1000);
    private final AtomicLong pushCount = new AtomicLong(0);
    private final AtomicLong dropPush = new AtomicLong(0);

    // V5.1优化指标
    private final AtomicLong metaMissedBySlotReplaced = new AtomicLong(0);  // Meta丢失原因：Slot被覆盖
    private final AtomicLong plaheadCatchupCount = new AtomicLong(0);  // playhead追赶次数
    private final AtomicLong missingFrameRepeatCount = new AtomicLong(0);  // 缺帧重复次数
    private final AtomicLong tripleInferenceCount = new AtomicLong(0);  // 三帧并发推理次数

    // 端到端
    private final PercentileMetric e2eDelayMs = new PercentileMetric(1000);

    // ==================== 解码 ====================

    public void recordDecode() {
        decodeCount.incrementAndGet();
    }

    public void recordDropDecode() {
        dropDecode.incrementAndGet();
    }

    // ==================== AI ====================

    public void recordInfer(long ms) {
        inferMs.record(Math.max(0, ms));
    }

    public void recordAiQueueWait(long ms) {
        aiQueueWaitMs.record(Math.max(0, ms));
    }

    public void recordDropAi() {
        dropAi.incrementAndGet();
    }

    // 新增方法
    public void recordAiTimeout() {
        aiTimeout.incrementAndGet();
    }

    public void recordAiError() {
        aiError.incrementAndGet();
    }

    public void recordAiNoResult() {
        aiNoResult.incrementAndGet();
    }

    // 推流错误
    public void recordPushError() {
        dropPush.incrementAndGet();
    }

    public long getLastE2E() {
        return e2eDelayMs.getLastValue();
    }

    public long getInferP95() {
        return inferMs.getPercentile(95);
    }

    // ==================== Meta ====================

    public void recordMetaStored() {
        metaStored.incrementAndGet();
    }

    public void recordMetaHit() {
        metaHit.incrementAndGet();
    }

    public void recordMetaHold() {
        metaHold.incrementAndGet();
    }

    public void recordMetaMissed(String reason) {
        if ("slot_replaced".equals(reason)) {
            metaMissedBySlotReplaced.incrementAndGet();
        }
        metaMiss.incrementAndGet();
    }

    /**
     * V5.1记录playhead追赶
     */
    public void recordPlayheadCatchup(long step) {
        plaheadCatchupCount.incrementAndGet();
    }

    /**
     * V5.1记录缺帧重复
     */
    public void recordMissingFrameRepeat() {
        missingFrameRepeatCount.incrementAndGet();
    }

    /**
     * V5.1记录三帧并发推理
     */
    public void recordTripleInference() {
        tripleInferenceCount.incrementAndGet();
    }

    // ==================== 推流 ====================

    public void recordPush(long recordMsValue) {
        this.recordMs.record(Math.max(0, recordMsValue));
        pushCount.incrementAndGet();
    }

    public void recordDropPush() {
        dropPush.incrementAndGet();
    }

    // ==================== 端到端 ====================

    public void recordE2E(long ms) {
        e2eDelayMs.record(Math.max(0, ms));
    }

    // ==================== 查询 ====================

    public double getMetaHitRate() {
        long total = metaHit.get() + metaMiss.get();
        return total > 0 ? (metaHit.get() * 100.0 / total) : 0;
    }

    public double getMetaHoldRate() {
        long total = metaHit.get() + metaHold.get() + metaMiss.get();
        return total > 0 ? (metaHold.get() * 100.0 / total) : 0;
    }

    /**
     * 生成完整报告（V5.1增强版）
     */
    public String generateReport() {
        return String.format("""
            [V5.1 性能指标]
            ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
            解码: decode=%d, drop=%d
            AI推理: p50=%dms, p95=%dms, p99=%dms, timeout=%d, error=%d
            AI队列等待: p50=%dms, p95=%dms, p99=%dms, drop=%d
            Meta: stored=%d, hit=%d(%.1f%%), hold=%d(%.1f%%), miss=%d (slot_replaced=%d)
            推流: count=%d, record_p50=%dms, record_p95=%dms, drop=%d
            端到端延迟: p50=%dms, p95=%dms, p99=%dms
            V5.1优化: playhead_catchup=%d, missing_frame_repeat=%d, triple_inference=%d
            ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
            """,
            decodeCount.get(), dropDecode.get(),
            inferMs.getPercentile(50),
            inferMs.getPercentile(95),
            inferMs.getPercentile(99),
            aiTimeout.get(),
            aiError.get(),
            aiQueueWaitMs.getPercentile(50),
            aiQueueWaitMs.getPercentile(95),
            aiQueueWaitMs.getPercentile(99),
            dropAi.get(),
            metaStored.get(),
            metaHit.get(), getMetaHitRate(),
            metaHold.get(), getMetaHoldRate(),
            metaMiss.get(),
            metaMissedBySlotReplaced.get(),
            pushCount.get(),
            recordMs.getPercentile(50),
            recordMs.getPercentile(95),
            dropPush.get(),
            e2eDelayMs.getPercentile(50),
            e2eDelayMs.getPercentile(95),
            e2eDelayMs.getPercentile(99),
            plaheadCatchupCount.get(),
            missingFrameRepeatCount.get(),
            tripleInferenceCount.get()
        );
    }

    /**
     * 重置所有计数器
     */
    public void reset() {
        inferMs.clear();
        aiQueueWaitMs.clear();
        recordMs.clear();
        e2eDelayMs.clear();
    }

    /**
     * 百分位指标（滑动窗口）
     */
    private static class PercentileMetric {
        private final int maxSize;
        private final ConcurrentLinkedQueue<Long> values = new ConcurrentLinkedQueue<>();
        private volatile long lastValue = 0;

        public PercentileMetric(int maxSize) {
            this.maxSize = maxSize;
        }

        public void record(long value) {
            lastValue = value;
            values.offer(value);
            while (values.size() > maxSize) {
                values.poll();
            }
        }

        public long getLastValue() {
            return lastValue;
        }

        public long getPercentile(double percentile) {
            List<Long> snapshot = new ArrayList<>(values);
            if (snapshot.isEmpty()) {
                return 0;
            }
            Collections.sort(snapshot);
            int index = (int) Math.ceil(snapshot.size() * percentile / 100.0) - 1;
            index = Math.max(0, Math.min(index, snapshot.size() - 1));
            return snapshot.get(index);
        }

        public void clear() {
            values.clear();
            lastValue = 0;
        }
    }
}

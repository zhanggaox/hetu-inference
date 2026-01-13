package org.dromara.ai.runtime.v5;

import lombok.extern.slf4j.Slf4j;
import org.bytedeco.opencv.opencv_core.Mat;
import java.util.concurrent.atomic.AtomicLong;

/**
 * V5 环形缓冲区 - O(1)映射 + seq并发安全 + Mat生命周期管理
 *
 * 核心原则：
 * 1. slotIndex = frameId % capacity，O(1)查询
 * 2. volatile seq发布标记，保证并发可见性
 * 3. RingBuffer接管Mat生命周期：覆盖时release旧Mat
 * 4. 消费者只读，不得release slot.mat
 *
 * @author zhanggaoxue
 * @since 2025-12-30
 */
@Slf4j
public class RingBufferV5 {

    private final FrameSlot[] slots;
    private final int capacity;

    private volatile long latestFrameId = 0;

    private final AtomicLong writeCount = new AtomicLong(0);
    private final AtomicLong hitCount = new AtomicLong(0);
    private final AtomicLong missCount = new AtomicLong(0);

    public RingBufferV5(int capacity) {
        this.capacity = capacity;
        this.slots = new FrameSlot[capacity];

        // 初始化槽位
        for (int i = 0; i < capacity; i++) {
            this.slots[i] = new FrameSlot();
        }

        log.info("[RingBufferV5] 初始化: capacity={}", capacity);
    }

    /**
     * 写入帧（接管Mat生命周期：覆盖时release旧Mat）
     * 使用putAndOwn而不是put，表示Mat所有权转移给RingBuffer
     */
    public void putAndOwn(long frameId, long ptsUs, Mat mat) {
        if (mat == null || mat.isNull()) {
            log.warn("[RingBufferV5] putAndOwn: mat为null，frameId={}", frameId);
            return;
        }

        int idx = (int) (frameId % capacity);
        FrameSlot slot = slots[idx];

        // slot.updateAndPublish 会自动释放旧Mat
        slot.updateAndPublish(frameId, ptsUs, mat);

        latestFrameId = frameId;
        writeCount.incrementAndGet();
    }

    /**
     * 获取帧（O(1)映射 + seq并发检查）
     * 禁用内部miss统计，改由上层（推流线程）选择性统计
     * 原因：同一帧可能被查询多次，导致重复统计
     */
    public FrameSlot get(long frameId) {
        if (frameId <= 0 || frameId > latestFrameId) {
            return null;
        }

        // 检查是否已被覆盖（窗口外）
        if (latestFrameId - frameId >= capacity) {
            return null;
        }

        // O(1)映射
        int idx = (int) (frameId % capacity);
        FrameSlot slot = slots[idx];

        // seq检查：保证数据一致性和并发可见性
        if (slot.isValid(frameId)) {
            hitCount.incrementAndGet();
            return slot;
        }

        // 移除这里的missCount统计，改由上层决定是否统计
        return null;
    }

    /**
     * 等待首帧（阻塞直到有数据）
     */
    public FrameSlot waitLatest(long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;

        while (System.currentTimeMillis() < deadline) {
            long latest = latestFrameId;
            if (latest > 0) {
                FrameSlot slot = get(latest);
                if (slot != null) {
                    return slot;
                }
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }

        return null;
    }

    /**
     * 获取最新帧
     */
    public FrameSlot getLatest() {
        long latest = latestFrameId;
        return latest > 0 ? get(latest) : null;
    }

    /**
     * 获取最新frameId
     */
    public long getLatestFrameId() {
        return latestFrameId;
    }

    /**
     * 获取统计信息
     */
    public String getStats() {
        long total = hitCount.get() + missCount.get();
        double hitRate = total > 0 ? (hitCount.get() * 100.0 / total) : 0;

        return String.format("写入=%d, 命中=%d, 未命中=%d, 命中率=%.1f%%",
            writeCount.get(), hitCount.get(), missCount.get(), hitRate);
    }

    /**
     * 清空
     */
    public void clear() {
        for (int i = 0; i < capacity; i++) {
            FrameSlot slot = slots[i];
            if (slot != null && slot.getMat() != null) {
                try {
                    slot.getMat().release();
                } catch (Exception ignored) {
                }
            }
            slots[i] = new FrameSlot();
        }
        latestFrameId = 0;
        log.info("[RingBufferV5] 已清空");
    }
}

package org.dromara.ai.runtime;

import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.runtime.FrameBytes;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 保新弃旧队列
 *
 * 核心原则：
 * 1. 实时视频必须保持最新，不能堆积旧帧
 * 2. 队列满时丢弃最旧帧，塞入最新帧
 * 3. 统计丢弃数量，用于监控
 *
 * @author zhanggaoxue
 * @since 2025-12-30
 */
@Slf4j
public class DropOldestQueue {

    private final ArrayBlockingQueue<FrameBytes> queue;
    private final int capacity;
    private final AtomicLong offeredCount = new AtomicLong(0);
    private final AtomicLong droppedCount = new AtomicLong(0);

    public DropOldestQueue(int capacity) {
        this.capacity = capacity;
        this.queue = new ArrayBlockingQueue<>(capacity);

        log.info("[DropOldestQueue] 初始化: capacity={}", capacity);
    }

    /**
     * 投递帧（满则丢弃最旧）
     */
    public void offer(FrameBytes fb) {
        offeredCount.incrementAndGet();

        // 尝试直接入队
        if (queue.offer(fb)) {
            return;
        }

        // 队列满，丢弃最旧
        FrameBytes oldest = queue.poll();
        if (oldest != null) {
            // 释放旧帧的Mat
            if (oldest.getMat() != null && !oldest.getMat().isNull()) {
                oldest.getMat().release();
            }
            long dropped = droppedCount.incrementAndGet();

            // 避免高频丢帧时刷屏导致I/O阻塞（表现为周期性卡顿）
            if (dropped <= 3 || (dropped % 100) == 0) {
                log.warn("[DropOldestQueue] 丢弃旧帧: frameId={}, 队列已满 (dropped={})",
                    oldest.getFrameId(), dropped);
            }
        }

        // 塞入最新帧
        if (!queue.offer(fb)) {
            // 理论上不会走到这里
            log.error("[DropOldestQueue] 入队失败: frameId={}", fb.getFrameId());
            if (fb.getMat() != null) {
                fb.getMat().release();
            }
        }
    }

    /**
     * 别名：offerDropOldest (与伪代码一致)
     */
    public void offerDropOldest(FrameBytes fb) {
        this.offer(fb);
    }

    /**
     * 获取帧
     */
    public FrameBytes poll(long timeout, TimeUnit unit) throws InterruptedException {
        return queue.poll(timeout, unit);
    }

    /**
     * 获取队列大小
     */
    public int size() {
        return queue.size();
    }

    /**
     * 获取统计信息
     */
    public String getStats() {
        long total = offeredCount.get();
        long dropped = droppedCount.get();
        double dropRate = total > 0 ? (dropped * 100.0 / total) : 0;

        return String.format("offered=%d, dropped=%d(%.1f%%), size=%d/%d",
            total, dropped, dropRate, queue.size(), capacity);
    }

    /**
     * 清空队列
     */
    public void clear() {
        FrameBytes fb;
        int count = 0;
        while ((fb = queue.poll()) != null) {
            if (fb.getMat() != null && !fb.getMat().isNull()) {
                fb.getMat().release();
            }
            count++;
        }
        log.info("[DropOldestQueue] 清空: 释放{}个帧", count);
    }
}

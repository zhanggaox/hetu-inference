package org.dromara.ai.runtime;

import lombok.extern.slf4j.Slf4j;
import org.bytedeco.opencv.opencv_core.Mat;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 帧环形缓冲区 - 替代Redis的高性能内存缓存
 * 用于推流端快速查找最近N帧的raw图像
 *
 * @author zhanggaoxue
 * @since 2025-12-30
 */
@Slf4j
public class FrameRingBuffer {
    
    private final FrameSlot[] buffer;
    private final int capacity;
    private final AtomicInteger writeIndex = new AtomicInteger(0);
    private final AtomicLong totalWrites = new AtomicLong(0);
    private final AtomicLong hits = new AtomicLong(0);
    private final AtomicLong misses = new AtomicLong(0);
    
    public FrameRingBuffer(int capacity) {
        this.capacity = capacity;
        this.buffer = new FrameSlot[capacity];
        for (int i = 0; i < capacity; i++) {
            buffer[i] = new FrameSlot();
        }
        log.info("FrameRingBuffer初始化: capacity={}, 内存占用约={}MB", 
            capacity, capacity * 640 * 640 * 3 / 1024 / 1024);
    }
    
    /**
     * 写入帧（会自动覆盖最旧的）
     */
    public void put(long frameId, int frameIndex, long pts, Mat mat) {
        int idx = writeIndex.getAndIncrement() % capacity;
        FrameSlot slot = buffer[idx];
        
        // 释放旧帧
        synchronized (slot) {
            if (slot.mat != null && !slot.mat.isNull()) {
                slot.mat.release();
            }
            
            slot.frameId = frameId;
            slot.frameIndex = frameIndex;
            slot.pts = pts;
            slot.mat = mat.clone(); // 必须clone，避免外部释放
            slot.timestamp = System.currentTimeMillis();
        }
        
        totalWrites.incrementAndGet();
    }
    
    /**
     * 按frameId查找（O(n)，但n很小，通常<60）
     */
    public Mat get(long frameId) {
        for (FrameSlot slot : buffer) {
            synchronized (slot) {
                if (slot.frameId == frameId && slot.mat != null && !slot.mat.isNull()) {
                    hits.incrementAndGet();
                    return slot.mat.clone(); // 返回clone，避免外部修改
                }
            }
        }
        misses.incrementAndGet();
        return null;
    }
    
    /**
     * 获取最近的一帧（用于meta迟到时的降级策略）
     */
    public Mat getLatest() {
        int latestIdx = (writeIndex.get() - 1 + capacity) % capacity;
        FrameSlot slot = buffer[latestIdx];
        
        synchronized (slot) {
            if (slot.mat != null && !slot.mat.isNull()) {
                return slot.mat.clone();
            }
        }
        return null;
    }
    
    /**
     * 清理过期帧（例如超过2秒的）
     */
    public void cleanup(long maxAgeMs) {
        long now = System.currentTimeMillis();
        int cleaned = 0;
        
        for (FrameSlot slot : buffer) {
            synchronized (slot) {
                if (slot.mat != null && (now - slot.timestamp) > maxAgeMs) {
                    slot.mat.release();
                    slot.mat = null;
                    slot.frameId = -1;
                    cleaned++;
                }
            }
        }
        
        if (cleaned > 0) {
            log.debug("RingBuffer清理过期帧: 清理数量={}, 总容量={}", cleaned, capacity);
        }
    }
    
    /**
     * 释放所有资源
     */
    public void releaseAll() {
        for (FrameSlot slot : buffer) {
            synchronized (slot) {
                if (slot.mat != null && !slot.mat.isNull()) {
                    slot.mat.release();
                    slot.mat = null;
                }
            }
        }
        log.info("RingBuffer已释放所有帧");
    }
    
    /**
     * 获取统计信息
     */
    public String getStats() {
        long totalRequests = hits.get() + misses.get();
        double hitRate = totalRequests > 0 ? (hits.get() * 100.0 / totalRequests) : 0;
        return String.format("写入=%d, 命中=%d, 未命中=%d, 命中率=%.1f%%", 
            totalWrites.get(), hits.get(), misses.get(), hitRate);
    }
    
    /**
     * 帧槽位
     */
    private static class FrameSlot {
        volatile long frameId = -1;
        volatile int frameIndex = -1;
        volatile long pts = -1;
        volatile Mat mat;
        volatile long timestamp;
    }
}

package org.dromara.ai.runtime.v5;

import lombok.extern.slf4j.Slf4j;
import org.bytedeco.opencv.opencv_core.Mat;
import org.bytedeco.opencv.opencv_core.Size;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * V5 Mat内存池
 * 
 * 用途：复用Mat内存，减少频繁malloc/free导致的性能抖动
 * 
 * @author zhanggaoxue
 * @since 2025-12-30
 */
@Slf4j
public class MatPool {
    
    private final BlockingQueue<Mat> pool;
    private final int width;
    private final int height;
    private final int type;
    private final int poolSize;
    
    private final AtomicInteger allocCount = new AtomicInteger(0);
    private final AtomicInteger recycleCount = new AtomicInteger(0);
    
    public MatPool(int width, int height, int type, int poolSize) {
        this.width = width;
        this.height = height;
        this.type = type;
        this.poolSize = poolSize;
        this.pool = new ArrayBlockingQueue<>(poolSize);
        
        log.info("[MatPool] 初始化: {}x{}, poolSize={}", width, height, poolSize);
    }
    
    /**
     * 获取Mat（优先从池中取，池空则新建）
     */
    public Mat acquire() {
        Mat mat = pool.poll();
        if (mat == null) {
            mat = new Mat(height, width, type);
            allocCount.incrementAndGet();
        } else {
            recycleCount.incrementAndGet();
        }
        return mat;
    }
    
    /**
     * 归还Mat到池中
     */
    public void release(Mat mat) {
        if (mat == null || mat.isNull()) {
            return;
        }
        
        // 检查尺寸是否匹配
        if (mat.cols() != width || mat.rows() != height) {
            log.warn("[MatPool] 尺寸不匹配，直接释放: {}x{} vs {}x{}", 
                mat.cols(), mat.rows(), width, height);
            mat.release();
            return;
        }
        
        // 尝试归还池中
        if (!pool.offer(mat)) {
            // 池满，直接释放
            mat.release();
        }
    }
    
    /**
     * 清空池
     */
    public void clear() {
        Mat mat;
        int count = 0;
        while ((mat = pool.poll()) != null) {
            mat.release();
            count++;
        }
        log.info("[MatPool] 清空: 释放{}个Mat", count);
    }
    
    /**
     * 获取统计信息
     */
    public String getStats() {
        return String.format("alloc=%d, recycle=%d, pooled=%d/%d, hit_rate=%.1f%%",
            allocCount.get(),
            recycleCount.get(),
            pool.size(),
            poolSize,
            recycleCount.get() * 100.0 / Math.max(1, allocCount.get() + recycleCount.get())
        );
    }
}

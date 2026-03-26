package org.dromara.ai.runtime;

import lombok.extern.slf4j.Slf4j;
import org.bytedeco.opencv.opencv_core.Mat;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Mat 复用池（固定尺寸/类型）。
 * 说明：尺寸/类型固定；若源分辨率变化，请重建 MatPool。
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
    private final AtomicInteger reuseCount = new AtomicInteger(0);

    public MatPool(int width, int height, int type, int poolSize) {
        this.width = width;
        this.height = height;
        this.type = type;
        this.poolSize = Math.max(1, poolSize);
        this.pool = new ArrayBlockingQueue<>(this.poolSize);
        log.info("[MatPool] init: {}x{}, type={}, poolSize={}", width, height, type, this.poolSize);
    }

    public boolean matches(int width, int height, int type) {
        return this.width == width && this.height == height && this.type == type;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public int getType() {
        return type;
    }

    /** 获取 Mat（优先从池中取，池空则新建） */
    public Mat acquire() {
        Mat mat = pool.poll();
        if (mat == null) {
            mat = new Mat(height, width, type);
            allocCount.incrementAndGet();
            return mat;
        }
        reuseCount.incrementAndGet();
        return mat;
    }

    /** 归还 Mat（池满则 release） */
    public void release(Mat mat) {
        if (mat == null || mat.isNull()) {
            return;
        }

        try {
            if (mat.cols() != width || mat.rows() != height || mat.type() != type) {
                log.warn("[MatPool] mismatch, release directly: got={}x{} type={}, expect={}x{} type={}",
                    mat.cols(), mat.rows(), mat.type(), width, height, type);
                mat.release();
                return;
            }
        } catch (Throwable t) {
            try { mat.release(); } catch (Throwable ignore) {}
            return;
        }

        if (!pool.offer(mat)) {
            try { mat.release(); } catch (Throwable ignore) {}
        }
    }

    /** 清空池 */
    public void clear() {
        Mat mat;
        int count = 0;
        while ((mat = pool.poll()) != null) {
            try { mat.release(); } catch (Throwable ignore) {}
            count++;
        }
        log.info("[MatPool] clear: released {} mats", count);
    }

    public String getStats() {
        int a = allocCount.get();
        int r = reuseCount.get();
        int total = Math.max(1, a + r);
        return String.format("alloc=%d, reuse=%d, pooled=%d/%d, hit=%.1f%%",
            a, r, pool.size(), poolSize, (r * 100.0) / total);
    }
}

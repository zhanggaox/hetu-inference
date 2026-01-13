package org.dromara.ai.runtime.v5;

import lombok.Getter;
import org.bytedeco.opencv.opencv_core.Mat;

/**
 * V5 帧槽 - RingBuffer内的槽位对象（可变）
 *
 * 核心原则：
 * 1. frameId由解码线程生成，单调递增
 * 2. Mat所有权归RingBuffer，由MatPool统一管理
 * 3. 使用volatile seq作为发布标记，保证并发可见性
 * 4. 消费者只读，不得release/修改slot.mat
 *
 * @author zhanggaoxue
 * @since 2025-12-30
 */
@Getter
public class FrameSlot {

    /**
     * 发布标记：用于并发可见性保证
     * put时最后写seq=frameId，get时先读seq
     * 若seq != frameId，表示数据半写或已被覆盖
     */
    private volatile long seq = -1;

    /**
     * 全局唯一帧ID（单调递增）
     */
    private long frameId;

    /**
     * 视频流PTS时间戳（微秒）
     */
    private long ptsUs;

    /**
     * 原始帧Mat（只读，不得release/修改）
     */
    private Mat mat;

    /**
     * 帧宽度
     */
    private int width;

    /**
     * 帧高度
     */
    private int height;

    /**
     * 创建时间（纳秒）
     */
    private long createNanos;

    public FrameSlot() {
        // 默认构造，供RingBuffer复用
    }

    /**
     * 更新槽位数据（解码线程专用）
     * 最后更新seq以发布数据
     */
    public void updateAndPublish(long frameId, long ptsUs, Mat mat) {
        // 先释放旧Mat（如果有）
        if (this.mat != null && !this.mat.isNull()) {
            try {
                this.mat.release();
            } catch (Exception ignored) {
            }
        }

        // 写入新数据
        this.frameId = frameId;
        this.ptsUs = ptsUs;
        this.mat = mat;
        if (mat != null && !mat.isNull()) {
            this.width = mat.cols();
            this.height = mat.rows();
        } else {
            this.width = 0;
            this.height = 0;
        }
        this.createNanos = System.nanoTime();

        // 最后发布：volatile写
        this.seq = frameId;
    }

    /**
     * 检查数据有效性（并发读取时使用）
     */
    public boolean isValid(long expectedFrameId) {
        return this.seq == expectedFrameId && this.frameId == expectedFrameId
            && this.mat != null && !this.mat.isNull();
    }

    /**
     * 获取帧年龄（毫秒）
     */
    public long getAgeMs() {
        return (System.nanoTime() - createNanos) / 1_000_000;
    }

    /**
     * 克隆Mat（消費者需要修改时使用）
     * 暗处理clone失败的情况
     */
    public Mat cloneMat() {
        if (mat == null || mat.isNull()) {
            return null;
        }

        try {
            Mat cloned = mat.clone();
            // 预防clone返回无效Mat
            if (cloned == null || cloned.isNull() || cloned.empty()) {
                return null;
            }
            return cloned;
        } catch (Exception e) {
            // clone失败（不应该抑制，让上层自己处理）
            return null;
        }
    }

    @Override
    public String toString() {
        return String.format("FrameSlot{id=%d, seq=%d, pts=%d, size=%dx%d, age=%dms}",
            frameId, seq, ptsUs, width, height, getAgeMs());
    }
}

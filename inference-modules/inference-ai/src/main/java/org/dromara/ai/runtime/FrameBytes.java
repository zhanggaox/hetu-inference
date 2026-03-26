package org.dromara.ai.runtime;

import lombok.Data;
import org.bytedeco.opencv.opencv_core.Mat;

/**
 * 帧数据
 *
 * @author zhanggaoxue
 * @since 2025-12-22  18:07:17
 */
@Data
public class FrameBytes {
    private final long frameId;
    private final int frameIndex;
    private final long ptsUs;  // PTS时间戳（微秒）
    private byte[] jpegBytes;
    private Mat mat;
    private final long timestamp;

    // 兼容构造函数
    public FrameBytes(int frameIndex, byte[] jpegBytes) {
        this.frameId = frameIndex;
        this.frameIndex = frameIndex;
        this.ptsUs = System.currentTimeMillis() * 1000;
        this.jpegBytes = jpegBytes;
        this.timestamp = System.currentTimeMillis();
    }

    public FrameBytes(int frameIndex, Mat mat) {
        this.frameId = frameIndex;
        this.frameIndex = frameIndex;
        this.ptsUs = System.currentTimeMillis() * 1000;
        this.mat = mat;
        this.timestamp = System.currentTimeMillis();
    }

    public FrameBytes(int frameIndex, byte[] jpegBytes, Mat mat) {
        this.frameId = frameIndex;
        this.frameIndex = frameIndex;
        this.ptsUs = System.currentTimeMillis() * 1000;
        this.jpegBytes = jpegBytes;
        this.mat = mat;
        this.timestamp = System.currentTimeMillis();
    }

    // 构造函数
    public FrameBytes(long frameId, long ptsUs, Mat mat) {
        this.frameId = frameId;
        this.frameIndex = (int) frameId;  // 兼容
        this.ptsUs = ptsUs;
        this.mat = mat;
        this.timestamp = System.currentTimeMillis();
    }

    public void release() {
        if (mat != null && !mat.isNull()) {
            mat.release();
            mat = null;
        }
    }
}

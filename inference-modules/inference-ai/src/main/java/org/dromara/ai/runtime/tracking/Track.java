package org.dromara.ai.runtime.tracking;

import org.dromara.ai.runtime.DetectionMeta;

/**
 * 轨迹状态
 *
 * 坐标系：与 DetectionMeta 保持一致（通常为原始帧分辨率坐标）。
 *
 * 自适应平滑策略：
 * - baseAlpha / baseBeta 为基线平滑参数（yml可配置）
 * - 当检测框与预测位置的残差（偏差）超过框尺寸的 adaptiveThresholdRatio 时，
 *   alpha/beta 自动放大，以快速追上目标实际位置
 * - 静止/慢速物体使用 baseAlpha/baseBeta，保持框稳定不抖动
 * - 一套参数适配不同速度场景
 */
final class Track {

    private final int id;
    private String label;

    // state: center/size
    private float cx;
    private float cy;
    private float w;
    private float h;

    // velocity per decode-frame
    private float vx;
    private float vy;
    private float vw;
    private float vh;

    // metadata
    private float lastConf;
    private String rgb;

    private long lastPredFrameId;
    private long lastUpdateFrameId;

    // ====== 自适应平滑参数 ======
    /** 位置平滑基线值：检测值的信任权重（0~1，越大越信任检测值） */
    private final float baseAlpha;
    /** 速度平滑基线值：新速度观测的信任权重（0~1，越大速度更新越快） */
    private final float baseBeta;
    /** 自适应触发阈值比例：残差超过框尺寸的此比例时启用自适应放大 */
    private static final float ADAPTIVE_THRESHOLD_RATIO = 0.10f;
    /** 自适应最大 alpha */
    private static final float MAX_ALPHA = 0.95f;
    /** 自适应最大 beta */
    private static final float MAX_BETA = 0.80f;

    int getId() {
        return id;
    }

    String getLabel() {
        return label;
    }

    Track(int id, String label, DetectionMeta.BBox init, float baseAlpha, float baseBeta) {
        this.id = id;
        this.label = label;
        this.baseAlpha = baseAlpha;
        this.baseBeta = baseBeta;
        this.rgb = init.getRgb();
        this.lastConf = init.getConfidence();
        float[] cwh = toCenterSize(init);
        this.cx = cwh[0];
        this.cy = cwh[1];
        this.w = cwh[2];
        this.h = cwh[3];
        this.vx = this.vy = this.vw = this.vh = 0f;
        this.lastPredFrameId = -1;
        this.lastUpdateFrameId = -1;
    }

    void predictTo(long frameId) {
        if (lastPredFrameId < 0) {
            lastPredFrameId = frameId;
            return;
        }
        long dt = frameId - lastPredFrameId;
        if (dt <= 0) {
            return;
        }
        float fdt = (float) dt;
        cx += vx * fdt;
        cy += vy * fdt;
        w += vw * fdt;
        h += vh * fdt;
        // clamp
        if (w < 2f) w = 2f;
        if (h < 2f) h = 2f;
        lastPredFrameId = frameId;
    }

    void updateWithDetection(long frameId, DetectionMeta.BBox det) {
        if (det == null) {
            return;
        }
        // ensure predicted to this frame
        predictTo(frameId);

        float[] cwh = toCenterSize(det);
        float mx = cwh[0], my = cwh[1], mw = cwh[2], mh = cwh[3];

        // residual based update
        long dt = (lastUpdateFrameId >= 0) ? Math.max(1L, frameId - lastUpdateFrameId) : 1L;
        float fdt = (float) dt;

        float prevCx = cx;
        float prevCy = cy;
        float prevW = w;
        float prevH = h;

        // ====== 自适应平滑：根据残差动态调整 alpha/beta ======
        // 残差 = 预测位置与检测位置的偏差
        float residual = Math.abs(mx - prevCx) + Math.abs(my - prevCy);
        // 阈值 = 框尺寸的 ADAPTIVE_THRESHOLD_RATIO
        float boxScale = (prevW + prevH) * 0.5f;
        float threshold = Math.max(2f, boxScale * ADAPTIVE_THRESHOLD_RATIO);
        // 自适应因子：残差越大 → ratio 越大 → alpha/beta 越大
        float ratio = Math.min(1.0f, residual / Math.max(1f, threshold));
        float alpha = baseAlpha + ratio * (MAX_ALPHA - baseAlpha);
        float beta = baseBeta + ratio * (MAX_BETA - baseBeta);

        // exponential smoothing for state
        cx = prevCx + alpha * (mx - prevCx);
        cy = prevCy + alpha * (my - prevCy);
        w = prevW + alpha * (mw - prevW);
        h = prevH + alpha * (mh - prevH);

        // velocity update (smoothed finite-difference)
        float nvx = (mx - prevCx) / fdt;
        float nvy = (my - prevCy) / fdt;
        float nvw = (mw - prevW) / fdt;
        float nvh = (mh - prevH) / fdt;
        vx = vx + beta * (nvx - vx);
        vy = vy + beta * (nvy - vy);
        vw = vw + beta * (nvw - vw);
        vh = vh + beta * (nvh - vh);

        lastUpdateFrameId = frameId;
        lastConf = det.getConfidence();
        if (det.getRgb() != null) {
            rgb = det.getRgb();
        }
        if (det.getLabel() != null) {
            this.label = det.getLabel();
        }
    }

    int getLostFrames(long currentFrameId) {
        if (lastUpdateFrameId < 0) {
            return Integer.MAX_VALUE;
        }
        long diff = currentFrameId - lastUpdateFrameId;
        if (diff < 0) {
            return 0;
        }
        if (diff > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return (int) diff;
    }

    DetectionMeta.BBox toBBox() {
        float x1 = cx - w / 2f;
        float y1 = cy - h / 2f;
        float x2 = cx + w / 2f;
        float y2 = cy + h / 2f;

        // 防守性：避免 NaN/Inf
        if (!isFinite(x1) || !isFinite(y1) || !isFinite(x2) || !isFinite(y2)) {
            x1 = y1 = 0f;
            x2 = y2 = 0f;
        }

        DetectionMeta.BBox b = new DetectionMeta.BBox(x1, y1, x2, y2, lastConf, label, rgb);
        b.setTrackId(id);
        return b;
    }

    /**
     * 非破坏性预测：计算在 frameId 时的预测框，但不修改内部状态。
     * 推流线程专用：避免推流的高频 predict 污染轨迹状态，导致 AI 更新时的修正偏移。
     */
    DetectionMeta.BBox toBBoxAt(long frameId) {
        // 基于当前状态 + 速度外推，不修改 cx/cy/lastPredFrameId
        long refFrame = lastPredFrameId >= 0 ? lastPredFrameId : frameId;
        long dt = frameId - refFrame;
        if (dt < 0) dt = 0;
        float fdt = (float) dt;

        float predCx = cx + vx * fdt;
        float predCy = cy + vy * fdt;
        float predW = w + vw * fdt;
        float predH = h + vh * fdt;
        if (predW < 2f) predW = 2f;
        if (predH < 2f) predH = 2f;

        float x1 = predCx - predW / 2f;
        float y1 = predCy - predH / 2f;
        float x2 = predCx + predW / 2f;
        float y2 = predCy + predH / 2f;

        if (!isFinite(x1) || !isFinite(y1) || !isFinite(x2) || !isFinite(y2)) {
            x1 = y1 = 0f;
            x2 = y2 = 0f;
        }

        DetectionMeta.BBox b = new DetectionMeta.BBox(x1, y1, x2, y2, lastConf, label, rgb);
        b.setTrackId(id);
        return b;
    }

    float getX1() { return cx - w / 2f; }
    float getY1() { return cy - h / 2f; }
    float getX2() { return cx + w / 2f; }
    float getY2() { return cy + h / 2f; }

    private static float[] toCenterSize(DetectionMeta.BBox b) {
        float x1 = b.getX1();
        float y1 = b.getY1();
        float x2 = b.getX2();
        float y2 = b.getY2();
        float w = Math.max(2f, x2 - x1);
        float h = Math.max(2f, y2 - y1);
        float cx = x1 + w / 2f;
        float cy = y1 + h / 2f;
        return new float[]{cx, cy, w, h};
    }

    private static boolean isFinite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }
}

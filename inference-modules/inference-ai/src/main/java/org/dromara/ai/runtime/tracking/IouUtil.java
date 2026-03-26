package org.dromara.ai.runtime.tracking;

import org.dromara.ai.runtime.DetectionMeta;

/**
 * IoU 工具（检测框 vs 轨迹预测框）
 */
final class IouUtil {

    private IouUtil() {
    }

    static double iou(DetectionMeta.BBox d, Track t) {
        if (d == null || t == null) {
            return 0.0;
        }

        float xx1 = Math.max(d.getX1(), t.getX1());
        float yy1 = Math.max(d.getY1(), t.getY1());
        float xx2 = Math.min(d.getX2(), t.getX2());
        float yy2 = Math.min(d.getY2(), t.getY2());

        float w = xx2 - xx1;
        float h = yy2 - yy1;
        if (w <= 0 || h <= 0) {
            return 0.0;
        }

        double inter = (double) w * (double) h;
        double areaD = Math.max(0.0, (double) (d.getX2() - d.getX1())) * Math.max(0.0, (double) (d.getY2() - d.getY1()));
        double areaT = Math.max(0.0, (double) (t.getX2() - t.getX1())) * Math.max(0.0, (double) (t.getY2() - t.getY1()));
        double union = areaD + areaT - inter;
        if (union <= 0) {
            return 0.0;
        }
        return inter / union;
    }
}

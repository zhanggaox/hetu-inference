package org.dromara.ai.runtime.tracking;

import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.runtime.DetectionMeta;

import java.util.*;

/**
 * 推流叠框跟踪管理器（工程落地版）
 *
 * 设计目标：
 * 1) 推流每帧都有框：推理低频提供检测框（校准），跟踪高频补帧。
 * 2) 不阻塞推流：推流线程只调用 predict(...) 获取当前帧框。
 * 3) 线程安全：AI线程 onDetections(...) 与推流线程 getOverlayMeta(...) 并发。
 *
 * 支持：
 * - SORT：单阶段 IoU 关联
 * - ByteTrack(简化版)：高/低阈值两阶段 IoU 关联（工程常用折中实现）
 */
@Slf4j
public class TrackerManager {

    private final String type;              // bytetrack | sort
    private final double iouThreshold;
    private final int maxLostFrames;        // 以 decode 帧为单位
    private final double highConf;
    private final double lowConf;
    private final boolean classAgnostic;
    private final float baseAlpha;
    private final float baseBeta;

    /**
     * 多类别隔离：不同 label 不互相抢轨迹。
     * 若 classAgnostic=true，则所有 label 共享一个 TrackerCore（用于去重/跨类关联）。
     */
    private final Map<String, TrackerCore> trackersByLabel = new HashMap<>();

    public TrackerManager(String type,
                          double iouThreshold,
                          int maxLostFrames,
                          double highConf,
                          double lowConf) {
        this(type, iouThreshold, maxLostFrames, highConf, lowConf, false, 0.75f, 0.25f);
    }

    public TrackerManager(String type,
                          double iouThreshold,
                          int maxLostFrames,
                          double highConf,
                          double lowConf,
                          boolean classAgnostic) {
        this(type, iouThreshold, maxLostFrames, highConf, lowConf, classAgnostic, 0.75f, 0.25f);
    }

    public TrackerManager(String type,
                          double iouThreshold,
                          int maxLostFrames,
                          double highConf,
                          double lowConf,
                          boolean classAgnostic,
                          float baseAlpha,
                          float baseBeta) {
        this.type = (type == null ? "bytetrack" : type).trim().toLowerCase(Locale.ROOT);
        this.iouThreshold = Math.max(0.01, Math.min(0.95, iouThreshold));
        this.maxLostFrames = Math.max(1, maxLostFrames);
        this.highConf = Math.max(0.0, Math.min(1.0, highConf));
        this.lowConf = Math.max(0.0, Math.min(1.0, lowConf));
        this.classAgnostic = classAgnostic;
        this.baseAlpha = Math.max(0.1f, Math.min(0.99f, baseAlpha));
        this.baseBeta = Math.max(0.05f, Math.min(0.99f, baseBeta));

        log.info("[Tracker] init: type={}, iouTh={}, maxLostFrames={}, highConf={}, lowConf={}, classAgnostic={}, alpha={}, beta={}",
            this.type, this.iouThreshold, this.maxLostFrames, this.highConf, this.lowConf, this.classAgnostic, this.baseAlpha, this.baseBeta);
    }

    /**
     * AI线程：推理产出检测框，更新/校准轨迹。
     *
     * 注意：若推理并发导致结果乱序，TrackerCore 内会按 frameId 忽略过旧输入。
     */
    public void onDetections(DetectionMeta meta) {
        if (meta == null || meta.getBoxes() == null || meta.getBoxes().isEmpty()) {
            return;
        }

        Map<String, List<DetectionMeta.BBox>> byLabel = new HashMap<>();
        for (DetectionMeta.BBox b : meta.getBoxes()) {
            if (b == null) {
                continue;
            }
            String label = b.getLabel() == null ? "__unknown__" : b.getLabel();
            byLabel.computeIfAbsent(label, k -> new ArrayList<>()).add(b);
        }

        synchronized (this) {
            if (this.classAgnostic) {
                // 合并所有 detection 到 unified 列表
                List<DetectionMeta.BBox> all = new ArrayList<>();
                for (List<DetectionMeta.BBox> list : byLabel.values()) {
                    all.addAll(list);
                }
                String label = "__ALL__";
                TrackerCore core = trackersByLabel.computeIfAbsent(label,
                    k -> new TrackerCore(this.type, this.iouThreshold, this.maxLostFrames, this.highConf, this.lowConf, label, this.baseAlpha, this.baseBeta));
                core.update(meta.getFrameId(), all);

            } else {
                for (Map.Entry<String, List<DetectionMeta.BBox>> e : byLabel.entrySet()) {
                    String label = e.getKey();
                    TrackerCore core = trackersByLabel.computeIfAbsent(label,
                        k -> new TrackerCore(this.type, this.iouThreshold, this.maxLostFrames, this.highConf, this.lowConf, label, this.baseAlpha, this.baseBeta));
                    core.update(meta.getFrameId(), e.getValue());
                }
            }
        }
    }

    /**
     * 推流线程：获取当前帧的“可叠加框”。
     *  - 有轨迹：返回 tracker 预测框（每帧都有）。
     *  - 无轨迹：返回 null（推流侧可回退到 metaCache/hold）。
     */
    public DetectionMeta getOverlayMeta(long frameId, long ptsUs, Long taskId, String cameraId) {
        synchronized (this) {
            if (trackersByLabel.isEmpty()) {
                return null;
            }
            List<DetectionMeta.BBox> boxes = new ArrayList<>();
            Iterator<Map.Entry<String, TrackerCore>> it = trackersByLabel.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<String, TrackerCore> e = it.next();
                TrackerCore core = e.getValue();
                List<DetectionMeta.BBox> pb = core.predict(frameId);
                if (pb != null && !pb.isEmpty()) {
                    boxes.addAll(pb);
                }
                if (core.isEmpty()) {
                    it.remove();
                }
            }

            if (boxes.isEmpty()) {
                return null;
            }

            DetectionMeta meta = new DetectionMeta();
            meta.setFrameId(frameId);
            meta.setPtsUs(ptsUs);
            meta.setTaskId(taskId);
            meta.setCameraId(cameraId);
            meta.setBoxes(boxes);
            meta.setCreateTimeMs(System.currentTimeMillis());
            return meta;
        }
    }
}

package org.dromara.ai.runtime.tracking;

import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.runtime.DetectionMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 单类别 Tracker（SORT/ByteTrack 简化工程版）
 */
@Slf4j
class TrackerCore {

    private final String type; // bytetrack | sort
    private final double iouTh;
    private final int maxLostFrames;
    private final double highConf;
    private final double lowConf;
    private final String label;
    private final float baseAlpha;
    private final float baseBeta;

    private final List<Track> tracks = new ArrayList<>();
    private int nextId = 1;

    // 处理乱序：只接受 frameId 单调递增的更新
    private long lastUpdateFrameId = -1;

    TrackerCore(String type, double iouTh, int maxLostFrames, double highConf, double lowConf, String label) {
        this(type, iouTh, maxLostFrames, highConf, lowConf, label, 0.75f, 0.25f);
    }

    TrackerCore(String type, double iouTh, int maxLostFrames, double highConf, double lowConf, String label,
               float baseAlpha, float baseBeta) {
        this.type = (type == null ? "bytetrack" : type).trim().toLowerCase(Locale.ROOT);
        this.iouTh = iouTh;
        this.maxLostFrames = maxLostFrames;
        this.highConf = highConf;
        this.lowConf = lowConf;
        this.label = label;
        this.baseAlpha = baseAlpha;
        this.baseBeta = baseBeta;
    }

    boolean isEmpty() {
        return tracks.isEmpty();
    }

    /**
     * 推理结果更新：frameId 对应的检测框（同一个 label）。
     */
    void update(long frameId, List<DetectionMeta.BBox> detections) {
        if (detections == null) {
            detections = Collections.emptyList();
        }
        if (lastUpdateFrameId >= 0 && frameId < lastUpdateFrameId) {
            // 乱序旧结果：忽略
            return;
        }
        lastUpdateFrameId = frameId;

        // 1) 预测所有轨迹到 frameId
        for (Track t : tracks) {
            t.predictTo(frameId);
        }

        // 2) 清理过期轨迹（预测后按 lost 判定）
        tracks.removeIf(t -> t.getLostFrames(frameId) > maxLostFrames);
        if (tracks.isEmpty()) {
            // 没有存量轨迹：按规则建新轨迹
            createTracksFromDetections(frameId, detections);
            return;
        }

        if ("sort".equals(type)) {
            matchAndUpdateSORT(frameId, detections);
        } else {
            // bytetrack (简化版)
            matchAndUpdateByteTrack(frameId, detections);
        }
    }

    /**
     * 推流侧预测：返回当前帧的预测框（该 label）。
     * 注意：使用非破坏性的 toBBoxAt，不修改 Track 内部状态。
     * 只有 update() 路径（AI线程）才调用 predictTo() 修改状态。
     */
    List<DetectionMeta.BBox> predict(long frameId) {
        if (tracks.isEmpty()) {
            return Collections.emptyList();
        }
        // 清理过期轨迹（基于 lastUpdateFrameId，不需要 predictTo）
        tracks.removeIf(t -> t.getLostFrames(frameId) > maxLostFrames);
        if (tracks.isEmpty()) {
            return Collections.emptyList();
        }

        // 非破坏性预测：每个 track 基于当前内部状态 + 速度外推到 frameId
        List<DetectionMeta.BBox> out = new ArrayList<>(tracks.size());
        for (Track t : tracks) {
            out.add(t.toBBoxAt(frameId));
        }
        return out;
    }

    private void matchAndUpdateSORT(long frameId, List<DetectionMeta.BBox> detections) {
        // greedy IoU matching
        List<Match> matches = computeMatches(detections);

        boolean[] detUsed = new boolean[detections.size()];
        boolean[] trkUsed = new boolean[tracks.size()];

        for (Match m : matches) {
            if (m.iou < iouTh) {
                break;
            }
            if (detUsed[m.detIdx] || trkUsed[m.trkIdx]) {
                continue;
            }
            detUsed[m.detIdx] = true;
            trkUsed[m.trkIdx] = true;
            Track t = tracks.get(m.trkIdx);
            DetectionMeta.BBox d = detections.get(m.detIdx);
            // 绑定 trackId：用于跨帧去重/下游告警
            d.setTrackId(t.getId());
            t.updateWithDetection(frameId, d);
        }

        // unmatched detections => new tracks
        for (int i = 0; i < detections.size(); i++) {
            if (!detUsed[i]) {
                Track nt = createOneTrack(frameId, detections.get(i));
                if (nt != null) {
                    detections.get(i).setTrackId(nt.getId());
                }
            }
        }
    }

    private void matchAndUpdateByteTrack(long frameId, List<DetectionMeta.BBox> detections) {
        // split into high / low
        List<DetectionMeta.BBox> high = new ArrayList<>();
        List<DetectionMeta.BBox> low = new ArrayList<>();
        for (DetectionMeta.BBox b : detections) {
            if (b == null) continue;
            if (b.getConfidence() >= highConf) {
                high.add(b);
            } else if (b.getConfidence() >= lowConf) {
                low.add(b);
            }
        }

        // stage1: match high
        boolean[] trkUsed = new boolean[tracks.size()];
        boolean[] hiUsed = new boolean[high.size()];
        List<Match> m1 = computeMatches(high);
        for (Match m : m1) {
            if (m.iou < iouTh) break;
            if (hiUsed[m.detIdx] || trkUsed[m.trkIdx]) continue;
            hiUsed[m.detIdx] = true;
            trkUsed[m.trkIdx] = true;
            Track t = tracks.get(m.trkIdx);
            DetectionMeta.BBox d = high.get(m.detIdx);
            d.setTrackId(t.getId());
            t.updateWithDetection(frameId, d);
        }

        // stage2: match low to remaining tracks with a slightly lower iou threshold
        double lowIouTh = Math.max(0.10, iouTh * 0.7);
        boolean[] loUsed = new boolean[low.size()];
        List<Match> m2 = computeMatches(low);
        for (Match m : m2) {
            if (m.iou < lowIouTh) break;
            if (loUsed[m.detIdx] || trkUsed[m.trkIdx]) continue;
            loUsed[m.detIdx] = true;
            trkUsed[m.trkIdx] = true;
            Track t = tracks.get(m.trkIdx);
            DetectionMeta.BBox d = low.get(m.detIdx);
            d.setTrackId(t.getId());
            t.updateWithDetection(frameId, d);
        }

        // create tracks only from unmatched HIGH detections
        for (int i = 0; i < high.size(); i++) {
            if (!hiUsed[i]) {
                Track nt = createOneTrack(frameId, high.get(i));
                if (nt != null) {
                    high.get(i).setTrackId(nt.getId());
                }
            }
        }
    }

    private void createTracksFromDetections(long frameId, List<DetectionMeta.BBox> dets) {
        for (DetectionMeta.BBox d : dets) {
            if (d == null) continue;
            // bytetrack: only high conf creates new tracks
            if (!"sort".equals(type) && d.getConfidence() < highConf) {
                continue;
            }
            Track nt = createOneTrack(frameId, d);
            if (nt != null) {
                d.setTrackId(nt.getId());
            }
        }
    }

    private Track createOneTrack(long frameId, DetectionMeta.BBox d) {
        if (d == null) {
            return null;
        }
        Track t = new Track(nextId++, label, d, baseAlpha, baseBeta);
        t.predictTo(frameId);
        t.updateWithDetection(frameId, d);
        tracks.add(t);
        return t;
    }

    private List<Match> computeMatches(List<DetectionMeta.BBox> dets) {
        if (dets == null || dets.isEmpty() || tracks.isEmpty()) {
            return Collections.emptyList();
        }
        List<Match> all = new ArrayList<>();
        for (int di = 0; di < dets.size(); di++) {
            DetectionMeta.BBox d = dets.get(di);
            if (d == null) continue;
            for (int ti = 0; ti < tracks.size(); ti++) {
                Track t = tracks.get(ti);
                double iou = IouUtil.iou(d, t);
                all.add(new Match(di, ti, iou));
            }
        }
        all.sort(Comparator.comparingDouble((Match m) -> m.iou).reversed());
        return all;
    }

    static class Match {
        final int detIdx;
        final int trkIdx;
        final double iou;

        Match(int detIdx, int trkIdx, double iou) {
            this.detIdx = detIdx;
            this.trkIdx = trkIdx;
            this.iou = iou;
        }
    }
}

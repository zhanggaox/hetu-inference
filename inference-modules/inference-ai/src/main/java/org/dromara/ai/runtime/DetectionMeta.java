package org.dromara.ai.runtime;

import lombok.Data;
import org.dromara.ai.domain.vo.AnalysisResultVo;

import java.util.List;

/**
 * 检测元数据 - 只传递bbox坐标，不传递图像
 * 用于推流端轻量级叠加，避免JPEG/Base64/Redis的性能开销
 *
 * @author zhanggaoxue
 * @since 2025-12-30
 */
@Data
public class DetectionMeta {
    /**
     * 唯一帧ID（基于PTS生成，强唯一）
     */
    private long frameId;
    
    /**
     * 帧索引（辅助字段）
     */
    private int frameIndex;
    
    /**
     * PTS时间戳（微秒）
     */
    private long pts;
    
    /**
     * 检测框列表
     */
    private List<BBox> boxes;
    
    /**
     * 元数据创建时间（用于TTL判断）
     */
    private long createTime;
    
    /**
     * 相机ID
     */
    private String cameraId;
    
    /**
     * 任务ID
     */
    private Long taskId;
    
    /**
     * 是否有效（用于框保持策略）
     */
    private boolean valid = true;
    
    public DetectionMeta(long frameId, int frameIndex, long pts, Long taskId, String cameraId) {
        this.frameId = frameId;
        this.frameIndex = frameIndex;
        this.pts = pts;
        this.taskId = taskId;
        this.cameraId = cameraId;
        this.createTime = System.currentTimeMillis();
    }
    
    /**
     * 从AI结果转换
     */
    public static DetectionMeta fromAnalysisResult(long frameId, int frameIndex, long pts, 
                                                   Long taskId, String cameraId,
                                                   AnalysisResultVo result) {
        DetectionMeta meta = new DetectionMeta(frameId, frameIndex, pts, taskId, cameraId);
        
        if (result != null && result.getBoxes() != null && !result.getBoxes().isEmpty()) {
            meta.setBoxes(result.getBoxes().stream()
                .map(box -> new BBox(
                    box.getX1(), box.getY1(), 
                    box.getX2(), box.getY2(),
                    box.getClassName(), box.getConfidence(), box.getRgb()
                ))
                .toList());
        }
        
        return meta;
    }
    
    /**
     * 检查是否过期（默认500ms TTL）
     */
    public boolean isExpired(long ttlMs) {
        return System.currentTimeMillis() - createTime > ttlMs;
    }
    
    /**
     * 轻量级边界框
     */
    @Data
    public static class BBox {
        private float x1;
        private float y1;
        private float x2;
        private float y2;
        private String label;
        private float confidence;
        private String rgb;
        
        public BBox(float x1, float y1, float x2, float y2, 
                   String label, float confidence, String rgb) {
            this.x1 = x1;
            this.y1 = y1;
            this.x2 = x2;
            this.y2 = y2;
            this.label = label;
            this.confidence = confidence;
            this.rgb = rgb;
        }
    }
}

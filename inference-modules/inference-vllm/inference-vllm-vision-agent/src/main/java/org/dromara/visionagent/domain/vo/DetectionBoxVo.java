package org.dromara.visionagent.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 检测框信息VO
 * 用于回调时传递检测框的详细数据
 *
 * @author zhanggaoxue
 * @since 2026-04-21
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DetectionBoxVo {

    /**
     * 标签名称
     */
    private String labelName;

    /**
     * 置信度分数
     */
    private Float score;

    /**
     * 边界框坐标（XYXY格式）
     */
    private Float x1;

    private Float y1;

    private Float x2;

    private Float y2;

    /**
     * 边界框坐标（XYWH格式）
     */
    private Float x;

    private Float y;

    private Float width;

    private Float height;

    /**
     * 检测框唯一ID
     */
    private String detectionId;
}

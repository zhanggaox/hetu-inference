package org.dromara.ai.domain;

import lombok.Data;

import java.util.List;

/**
 * ModelCondition
 *
 * @author zhanggaoxue
 * @since 2025-09-14  10:34:55
 */
@Data
public class ModelVersionCondition implements ModelCondition {

    private Integer imgsz;

    private Float conf;

    private Float iou;

    private Boolean half;

    private Boolean useTrack;

    private String tracker = "";
}
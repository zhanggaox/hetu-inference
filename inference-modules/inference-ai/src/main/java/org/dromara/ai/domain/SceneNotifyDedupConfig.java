package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 场景告警去重配置实体
 *
 * @author zhanggaoxue
 * @since 2026-04-24
 */
@Data
@TableName("ai_scene_notify_dedup_config")
public class SceneNotifyDedupConfig implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 场景ID
     */
    private Long sceneId;

    /**
     * 是否启用去重: 0-禁用, 1-启用
     */
    private Boolean enabled;

    /**
     * 已告警记忆时长(ms)
     */
    private Long expireMs;

    /**
     * 并发保护窗口(ms)
     */
    private Long pendingExpireMs;

    /**
     * 每任务最大记录数
     */
    private Integer maxEntries;

    /**
     * Tracker类型: bytetrack|sort
     */
    private String trackerType;

    /**
     * Tracker IoU阈值
     */
    private Double trackerIouThreshold;

    /**
     * Tracker最大丢失帧数
     */
    private Integer trackerMaxLostFrames;

    /**
     * Tracker高置信度阈值
     */
    private Double trackerHighConf;

    /**
     * Tracker低置信度阈值
     */
    private Double trackerLowConf;

    /**
     * 配置说明
     */
    private String description;

    /**
     * 创建者
     */
    @TableField(fill = FieldFill.INSERT)
    private Long createBy;

    /**
     * 创建时间
     */
    @TableField(fill = FieldFill.INSERT)
    private Date createTime;

    /**
     * 更新者
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updateBy;

    /**
     * 更新时间
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Date updateTime;
}

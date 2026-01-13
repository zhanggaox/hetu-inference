package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import org.dromara.ai.domain.vo.CameraSceneVo;
import org.dromara.ai.enumeration.AccessType;
import org.dromara.ai.enumeration.VideoConfigMode;
import org.dromara.ai.enumeration.CameraStatus;
import org.dromara.ai.service.ICameraSceneService;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 摄像头
 *
 * @author zhanggaoxue
 * @since 2025-08-18  15:44:27
 */
@Data
@TableName("ai_camera")
public class Camera implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    private String cameraId;

    private String cameraName;

    /**
     * 接入类型 视频流：VIDEO_STREAM 图片：IMAGE
     */
    private AccessType accessType;

    /**
     * 图片保留天数 默认30
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer imageRetentionDays;

    /**
     * 默认回调URL
     */
    private String callbackUrl;

    /**
     * 摄像头状态
     */
    private CameraStatus cameraStatus;

    /**
     * 视频流地址
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String streamUrl;

    /**
     * 配置模式:0-轮巡,1-实时
     */
    private VideoConfigMode configMode;

    /**
     * 轮巡间隔 （分钟）
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Integer patrolInterval;

    /**
     * 分析时间段，格式：[{"startTime":"00:00","endTime":"23:59"}]
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String analyzeTimeList;

    /**
     * 自定义字段
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private String custom;

    /**
     * 是否生成掩码信息
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Boolean isMask;

    /**
     * 是否生成多边形
     */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    private Boolean isPoly;

    /**
     * 模型参数
     */
    @TableField(value = "`condition`", updateStrategy = FieldStrategy.ALWAYS)
    private String condition;

    /**
     * 重试次数
     */
    private Integer retryCount;

    /**
     * 最大重试次数
     */
    private Integer maxRetryCount;

    /**
     * 配置场景
     */
    @TableField(exist = false)
    private List<Long> sceneIdList;

    /**
     * 创建时间
     */
    @TableField(fill = FieldFill.INSERT)
    private Date createTime;

    /**
     * 更新时间
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Date updateTime;

    @TableField(exist = false)
    private List<AnalyzeTime> analyzeTimeListObj;

    @Data
    public static class AnalyzeTime {
        private String startTime;
        private String endTime;
    }

    // 关联查询方法
//    public void loadSceneIds(ICameraSceneService cameraSceneService) {
//        if (this.cameraId != null) {
//            this.sceneIdList = cameraSceneService.selectSceneListByCameraId(this.cameraId)
//                .stream()
//                .map(CameraSceneVo::getSceneId)
//                .collect(Collectors.toList());
//        }
//    }
}

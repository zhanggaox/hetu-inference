package org.dromara.ai.domain.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;
import org.dromara.ai.enumeration.BatchItemType;
import org.dromara.ai.enumeration.BatchTaskStatus;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 批量任务子项视图对象
 *
 * @author zhanggaoxue
 * @since 2025-03-10
 */
@Data
public class BatchStaticTaskItemVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 子项 ID
     */
    private Long itemId;

    /**
     * 批量任务 ID
     */
    private Long batchTaskId;

    /**
     * 摄像头ID
     */
    private String cameraId;

    /**
     * 文件名称
     */
    private String fileName;

    /**
     * 文件类型
     */
    private BatchItemType fileType;

    /**
     * 文件URL
     */
    private String fileUrl;

    /**
     * 处理后的图片URL（图片类型）或视频处理结果图列表（视频类型）
     */
    private String processedImageUrl;

    /**
     * 视频处理结果图列表（仅视频类型使用）
     */
    private java.util.List<String> videoResultImages;

    /**
     * 子项状态
     */
    private BatchTaskStatus itemStatus;

    /**
     * 错误信息
     */
    private String errorMessage;

    /**
     * 重试次数
     */
    private Integer retryCount;

    /**
     * 下次重试时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date nextRetryTime;

    /**
     * 创建时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createTime;

    /**
     * 更新时间
     */
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date updateTime;
}

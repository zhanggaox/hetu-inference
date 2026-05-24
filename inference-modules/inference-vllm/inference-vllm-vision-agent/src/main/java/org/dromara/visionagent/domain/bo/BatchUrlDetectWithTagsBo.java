package org.dromara.visionagent.domain.bo;

import lombok.Data;

import java.util.List;

/**
 * 带标签选择的批量URL图片检测请求体
 *
 * @author zhanggaoxue
 * @since 2026-04-16
 */
@Data
public class BatchUrlDetectWithTagsBo {

    /**
     * 下游业务唯一ID
     */
    private String businessId;

    /**
     * 检测提示词
     */
    private String prompt;

    /**
     * 用户选择的标签列表
     */
    private List<String> selectedTags;

    /**
     * 媒体文件列表（支持图片和视频）
     */
    private List<MediaFileBo> fileList;

    /**
     * 回调地址（可选，任务完成后回调）
     */
    private String callbackUrl;

    /**
     * 调用方ID（可选）
     */
    private String callerId;

    /**
     * 扩展字段1
     */
    private String ext1;

    /**
     * 扩展字段2
     */
    private String ext2;
}

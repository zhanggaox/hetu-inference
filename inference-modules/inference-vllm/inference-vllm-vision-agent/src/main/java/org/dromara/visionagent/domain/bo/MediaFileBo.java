package org.dromara.visionagent.domain.bo;

import lombok.Data;

/**
 * 媒体文件信息（图片或视频）
 *
 * @author zhanggaoxue
 * @since 2026-04-21
 */
@Data
public class MediaFileBo {

    /**
     * 文件URL地址
     */
    private String fileUrl;

    /**
     * 文件类型：IMAGE-图片, VIDEO-视频
     */
    private String fileType;
}

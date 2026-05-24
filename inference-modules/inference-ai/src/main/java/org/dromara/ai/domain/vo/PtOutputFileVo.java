package org.dromara.ai.domain.vo;

import lombok.Data;

/**
 * PT测试输出文件VO
 *
 * @author zhanggaoxue
 * @since 2026-04-21
 */
@Data
public class PtOutputFileVo {
    /**
     * 文件名
     */
    private String fileName;

    /**
     * 完整路径
     */
    private String filePath;

    /**
     * 文件类型: image-图片, video-视频
     */
    private String fileType;

    /**
     * 文件大小(字节)
     */
    private Long fileSize;

    /**
     * 创建时间
     */
    private String createTime;
}

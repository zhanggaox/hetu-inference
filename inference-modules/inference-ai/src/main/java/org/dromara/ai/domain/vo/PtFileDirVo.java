package org.dromara.ai.domain.vo;

import lombok.Data;

import java.util.List;

/**
 * PT模型目录结构VO
 *
 * @author zhanggaoxue
 * @since 2026-04-13
 */
@Data
public class PtFileDirVo {
    /**
     * 名称(文件夹名或文件名)
     */
    private String name;

    /**
     * 完整路径
     */
    private String path;

    /**
     * 类型: folder-文件夹, file-文件
     */
    private String type;

    /**
     * 子项列表(仅文件夹类型有值)
     */
    private List<PtFileDirVo> children;
}

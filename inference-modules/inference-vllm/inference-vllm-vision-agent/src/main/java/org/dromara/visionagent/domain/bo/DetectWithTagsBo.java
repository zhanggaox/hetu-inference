package org.dromara.visionagent.domain.bo;

import lombok.Data;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 带标签选择的检测请求体
 *
 * @author zhanggaoxue
 * @since 2026-04-16
 */
@Data
public class DetectWithTagsBo {

    /**
     * 下游业务唯一ID
     */
    private String businessId;

    /**
     * 检测提示词（中文）
     */
    private String prompt;

    /**
     * 用户选择的标签列表
     */
    private List<String> selectedTags;

    /**
     * 回调地址
     */
    private String callbackUrl;

    /**
     * 扩展字段1
     */
    private String ext1;

    /**
     * 扩展字段2
     */
    private String ext2;
}

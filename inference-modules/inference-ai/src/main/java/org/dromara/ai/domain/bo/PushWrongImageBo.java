package org.dromara.ai.domain.bo;

import lombok.Data;
import org.dromara.ai.enumeration.SampleType;

import java.util.List;

/**
 * PushWrongImageBo
 *
 * @author zhanggaoxue
 * @since 2025-12-11  09:57:42
 */
@Data
public class PushWrongImageBo {

    /**
     * 告警推送id
     */
    private String callBackId;

    /**
     * 误识别图片(Base64编码)
     */
    private String imageBase64;

    /**
     * 误识别图片名称
     */
    private String imageName;

    /**
     * 所属场景ID列表
     */
    private List<String> sceneIdList;

    /**
     * 样本类型
     */
    private SampleType sampleType;
}

package org.dromara.ai.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.WrongImage;
import org.dromara.ai.enumeration.SampleType;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.List;

/**
 * WrongImageVo
 *
 * @author zhanggaoxue
 * @since 2025-12-11  10:18:04
 */
@Data
@AutoMapper(target = WrongImage.class)
public class WrongImageVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Id
     */
    private Long wrongImageId;

    /**
     * 误识别图片地址
     */
    private String imageUrl;

    /**
     * 误识别图片名称
     */
    private String imageName;

    /**
     * 所属场景ID列表
     */
    private List<Long> sceneIdList;

    /**
     * 所属场景名称列表
     */
    private List<String> sceneNameList;

    /**
     * 所属模型版本列表
     */
    private List<Long> modelVersionIdList;

    /**
     * 所属模型版本名称列表（版本号）
     */
    private List<String> modelVersionNameList;

    /**
     * 样本类型
     */
    private SampleType sampleType;

    private Date createTime;

    private Date updateTime;
}

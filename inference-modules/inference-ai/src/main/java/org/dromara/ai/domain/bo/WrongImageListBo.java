package org.dromara.ai.domain.bo;

import lombok.Data;
import org.dromara.ai.enumeration.SampleType;
import org.springframework.format.annotation.DateTimeFormat;

import java.util.Date;

@Data
public class WrongImageListBo {

    /**
     * 开始时间
     */
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date startTime;
    /**
     * 结束时间
     */
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date endTime;
    /**
     * 模型版本ID
     */
    private Long modelVersionId;
    /**
     * 场景ID
     */
    private Long sceneId;
    /**
     * 图片名称
     */
    private String imageName;
    /**
     * 样本类型
     */
    private SampleType sampleType;
}

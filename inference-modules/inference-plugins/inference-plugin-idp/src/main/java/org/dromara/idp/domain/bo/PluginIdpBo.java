package org.dromara.idp.domain.bo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.idp.domain.PluginIdp;
import org.dromara.idp.plugin.impl.IntrusionDetectionPlugin;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * PluginIdp业务对象
 *
 * @author zhanggaoxue
 * @since 2025-11-25
 */
@Data
//@AutoMapper(target = PluginIdp.class, reverseConvertGenerate = false)
public class PluginIdpBo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键ID
     */
    private Long idpId;

    /**
     * 摄像头ID
     */
    private String cameraId;

    /**
     * 围栏信息（多边形顶点坐标列表）
     */
    private List<IntrusionDetectionPlugin.FencePoint> fenceInfo;
}

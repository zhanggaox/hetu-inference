package org.dromara.ai.plugin;

import org.bytedeco.opencv.opencv_core.Mat;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.CyanobacteriaResultVO;
import org.dromara.ai.domain.vo.ResultCallBackVo;
import org.dromara.ai.domain.vo.SceneVo;

/**
 * AiPlugin AI插件接口 - 优化版本
 *
 * @author zhanggaoxue
 * @since 2025-11-24  15:50:21
 */
public interface AiPlugin {

    String getName();

    String getCode();

    String getVersion();

    default AnalysisResultVo processImageForBytesV2(CameraVo camera, Long taskId, String frameIndex,
                                                     byte[] jpegBytes, SceneVo scene, Mat mat) {
        return new AnalysisResultVo();
    }

    default CyanobacteriaResultVO cyanobacteriaHandle(ResultCallBackVo resultCallBackVo){
        return new CyanobacteriaResultVO();
    }
}

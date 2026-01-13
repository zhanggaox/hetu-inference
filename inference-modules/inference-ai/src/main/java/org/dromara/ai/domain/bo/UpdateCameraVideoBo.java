package org.dromara.ai.domain.bo;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * UpdateCameraVideoReq
 *
 * @author zhanggaoxue
 * @since 2025-07-18  16:50:31
 */
@Data
public class UpdateCameraVideoBo {

    /**
     * 摄像头列表
     */
    private List<CameraVideo> cameraList;

    @Data
    public static class CameraVideo {
        /**
         * 摄像头 id
         */
        private String cameraId;

        /**
         * rtsp 地址
         */
        private String streamUrl;
    }
}

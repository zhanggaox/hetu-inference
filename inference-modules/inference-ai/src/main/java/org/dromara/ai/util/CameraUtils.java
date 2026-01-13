package org.dromara.ai.util;

import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.Camera;
import org.dromara.ai.domain.vo.CameraVo;

import java.time.LocalTime;

/**
 * CameraUtils
 *
 * @author zhanggaoxue
 * @since 2025-09-17  10:12:04
 */
@Slf4j
public class CameraUtils {

    /**
     * 检查当前时间是否在摄像头的分析时间段内
     *
     * @param camera 摄像头
     * @return 是否在分析时间段内
     */
    public static boolean isInAnalysisTime(CameraVo camera) {
        // 如果没有设置分析时间段，则默认全天分析
        if (camera.getAnalyzeTimeListObj() == null || camera.getAnalyzeTimeListObj().isEmpty()) {
            return true;
        }

        LocalTime now = LocalTime.now();
        for (Camera.AnalyzeTime analyzeTime : camera.getAnalyzeTimeListObj()) {
            try {
                LocalTime startTime = LocalTime.parse(analyzeTime.getStartTime());
                LocalTime endTime = LocalTime.parse(analyzeTime.getEndTime());

                // 处理跨天情况（例如 22:00 - 06:00）
                if (startTime.isAfter(endTime)) {
                    // 跨天时间段，当前时间在开始时间之后或结束时间之前
                    if (now.isAfter(startTime) || now.isBefore(endTime)) {
                        return true;
                    }
                } else {
                    // 非跨天时间段，当前时间在开始和结束时间之间
                    if (!now.isBefore(startTime) && !now.isAfter(endTime)) {
                        return true;
                    }
                }
            } catch (Exception e) {
                log.warn("解析分析时间段失败: startTime={}, endTime={}",
                    analyzeTime.getStartTime(), analyzeTime.getEndTime(), e);
            }
        }

        return false;
    }

}

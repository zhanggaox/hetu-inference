package org.dromara.cyanobacteria.plugin.impl;

// 已弃用 gRPC/Proto
// import ai.Ai;
import org.dromara.ai.domain.vo.AnalysisResultVo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.domain.vo.CyanobacteriaResultVO;
import org.dromara.ai.domain.vo.ResultCallBackVo;
import org.dromara.ai.domain.vo.SceneVo;
import org.dromara.ai.plugin.AiPlugin;


public class CyanobacteriaPlugin implements AiPlugin {
    @Override
    public String getName() {
        return "蓝藻插件";
    }

    @Override
    public String getCode() {
        return "cyanobacteria-plugin";
    }

    @Override
    public String getVersion() {
        return "1.0.0";
    }

}

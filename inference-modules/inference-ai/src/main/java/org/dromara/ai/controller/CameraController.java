package org.dromara.ai.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.ai.domain.bo.CameraBo;
import org.dromara.ai.domain.vo.CameraVo;
import org.dromara.ai.service.ICameraService;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.validate.AddGroup;
import org.dromara.common.core.validate.EditGroup;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 摄像头管理
 *
 * @author zhanggaoxue
 * @since 2025-08-19  11:43:33
 */
@Slf4j
@RestController
@RequiredArgsConstructor
@RequestMapping("/cameras")
public class CameraController {
    private final ICameraService cameraService;

    /**
     * 创建或更新摄像头配置
     */
    @PostMapping("/config-camera")
    public R<CameraVo> saveCamera(@Validated @RequestBody CameraBo camera) {
        return R.ok(cameraService.saveOrUpdateCamera(camera));
    }

    /**
     * 获取摄像头详细信息
     */
    @GetMapping("/{cameraId}")
    public R<CameraVo> getInfo(@PathVariable String cameraId) {
        return R.ok(cameraService.getCameraById(cameraId));
    }

    /**
     * 删除摄像头
     */
    @DeleteMapping("/{cameraId}")
    public R<Void> remove(@PathVariable String cameraId) {
        cameraService.deleteCamera(cameraId);
        return R.ok();
    }

//    /**
//     * 启用摄像头
//     */
//    @PostMapping("/enable/{cameraId}")
//    public R<Void> enable(@PathVariable String cameraId) {
//        cameraService.updateCameraEnable(cameraId, true);
//        return R.ok();
//    }
//
//    /**
//     * 禁用摄像头
//     */
//    @PostMapping("/disable/{cameraId}")
//    public R<Void> disable(@PathVariable String cameraId) {
//        cameraService.updateCameraEnable(cameraId, false);
//        return R.ok();
//    }

    /**
     * 获取摄像头场景配置
     */
    @GetMapping("/scenes/{cameraId}")
    public R<List<Long>> getCameraScenes(@PathVariable String cameraId) {
        List<Long> sceneIds = cameraService.getSceneIdsByCameraId(cameraId);
        return R.ok(sceneIds);
    }

    /**
     * 保存摄像头场景配置
     */
    @PostMapping("/scenes/{cameraId}")
    public R<Void> saveCameraScenes(@PathVariable String cameraId, @RequestBody List<Long> sceneIds) {
        cameraService.saveCameraScenes(cameraId, sceneIds);
        return R.ok();
    }

    /**
     * 获取摄像头列表
     */
    @GetMapping("/list")
    public TableDataInfo<CameraVo> list(CameraBo bo, PageQuery pageQuery) {
      return cameraService.queryPageList(bo, pageQuery);
    }

}

package org.dromara.idp.controller;

import org.dromara.common.core.domain.R;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.idp.domain.bo.PluginIdpBo;
import org.dromara.idp.domain.vo.PluginIdpVo;
import org.dromara.idp.service.IPluginIdpService;
import org.springframework.context.annotation.Lazy;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 人员闯入插件
 *
 * @author zhanggaoxue
 * @since 2025-11-25
 */
@RestController
@RequestMapping("/plugin/idp")
public class PluginIdpController {

    private final IPluginIdpService pluginIdpService;

    @Lazy
    public PluginIdpController(IPluginIdpService pluginIdpService) {
        this.pluginIdpService = pluginIdpService;
    }

    /**
     * 根据摄像头ID查询围栏信息
     *
     * @param cameraId 摄像头ID
     * @return 围栏信息列表
     */
    @GetMapping("/fence/camera/{cameraId}")
    public R<List<PluginIdpVo>> getFenceByCameraId(@PathVariable String cameraId) {
        return R.ok(pluginIdpService.selectByCameraId(cameraId));
    }

    /**
     * 根据摄像头ID查询围栏信息
     *
     * @param idpId 围栏ID
     * @return 围栏信息
     */
    @GetMapping("/fence/{idpId}")
    public R<PluginIdpVo> getFenceByCameraId(@PathVariable Long idpId) {
        return R.ok(pluginIdpService.selectVoById(idpId));
    }

    /**
     * 新增围栏信息
     *
     * @param bo 围栏信息
     * @return 结果
     */
    @PostMapping("/fence")
    public R<Boolean> add(@RequestBody PluginIdpBo bo) {
        return R.ok(pluginIdpService.insert(bo));
    }

    /**
     * 更新围栏信息
     *
     * @param bo 围栏信息
     * @return 结果
     */
    @PutMapping("/fence")
    public R<Boolean> edit(@RequestBody PluginIdpBo bo) {
        return R.ok(pluginIdpService.update(bo));
    }

    /**
     * 删除围栏信息
     *
     * @param idpId 围栏ID
     * @return 结果
     */
    @DeleteMapping("/fence/{idpId}")
    public R<Boolean> remove(@PathVariable Long idpId) {
        return R.ok(pluginIdpService.deleteById(idpId));
    }

    /**
     * 获取摄像头列表
     */
    @GetMapping("/list")
    public TableDataInfo<PluginIdpVo> list(PluginIdpBo bo, PageQuery pageQuery) {
        return pluginIdpService.queryPageList(bo, pageQuery);
    }
}

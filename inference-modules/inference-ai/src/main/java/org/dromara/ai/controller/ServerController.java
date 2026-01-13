package org.dromara.ai.controller;

import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.bo.ServerBo;
import org.dromara.ai.domain.vo.ServerVo;
import org.dromara.ai.service.IServerService;
import org.dromara.common.core.domain.R;
import org.dromara.common.core.validate.AddGroup;
import org.dromara.common.core.validate.EditGroup;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.dromara.common.web.core.BaseController;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * 服务管理
 *
 * @author zhanggaoxue
 * @since 2025-09-11
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/servers")
public class ServerController extends BaseController {

    private final IServerService serverService;

    /**
     * 查询服务列表
     */
    @GetMapping("/list")
    public TableDataInfo<ServerVo> list(ServerBo bo, PageQuery pageQuery) {
        return serverService.queryPageList(bo,pageQuery);
    }

    /**
     * 获取服务详细信息
     */
    @GetMapping("/{serverId}")
    public R<ServerVo> getInfo(@PathVariable Long serverId) {
        return R.ok(serverService.selectServerById(serverId));
    }

    /**
     * 新增服务
     */
    @PostMapping
    public R<ServerVo> add(@Validated(AddGroup.class) @RequestBody ServerBo bo) {
        return R.ok(serverService.insertServer(bo));
    }

    /**
     * 修改服务
     */
    @PutMapping
    public R<ServerVo> edit(@Validated(EditGroup.class) @RequestBody ServerBo bo) {
        return R.ok(serverService.updateServer(bo));
    }

    /**
     * 删除服务
     */
    @DeleteMapping("/{serverIds}")
    public R<Void> remove(@PathVariable Long[] serverIds) {
        return toAjax(serverService.deleteServerByIds(serverIds) ? 1 : 0);
    }

    /**
     * 启用服务
     */
    @PostMapping("/enable/{serverId}")
    public R<Void> enable(@PathVariable Long serverId) {
        return toAjax(serverService.enableServer(serverId) ? 1 : 0);
    }

    /**
     * 禁用服务
     */
    @PostMapping("/disable/{serverId}")
    public R<Void> disable(@PathVariable Long serverId) {
        return toAjax(serverService.disableServer(serverId) ? 1 : 0);
    }

    /**
     * 下拉框数据
     * @param bo
     * @return
     */
    @GetMapping("/selectList")
    public R<List<ServerVo>> selectList(ServerBo bo) {
        return R.ok(serverService.selectServerList(bo));
    }

}

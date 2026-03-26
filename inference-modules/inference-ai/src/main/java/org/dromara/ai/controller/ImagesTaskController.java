package org.dromara.ai.controller;


import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.ImageProcessingTask;
import org.dromara.ai.domain.bo.ImageProcessingBo;
import org.dromara.ai.service.IImageProcessingTaskService;
import org.dromara.common.core.domain.R;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RequiredArgsConstructor
@RestController
@RequestMapping("/imagesTask")
public class ImagesTaskController {

    private final IImageProcessingTaskService imageProcessingTaskService;

    /**
     *  @author: wang jun
     *  @Date: 2026/1/9
     *  @Description: 图片处理任务
     */

    @GetMapping("list")
    public TableDataInfo<ImageProcessingTask> list(ImageProcessingBo bo, PageQuery pageQuery) {
        return imageProcessingTaskService.queryPageList(bo,pageQuery);
    }
    /**
     *  @author: wang jun
     *  @Date: 2026/1/9
     *  @Description: 图片处理任务详情
     */
    @GetMapping("/{taskId}")
    public R<ImageProcessingTask> getTaskById(@PathVariable Long taskId){
        return R.ok(imageProcessingTaskService.getTaskById(taskId));
    }

}

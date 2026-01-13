package org.dromara.ai.controller;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.dromara.ai.domain.bo.WrongImageBo;
import org.dromara.ai.domain.bo.WrongImageListBo;
import org.dromara.ai.domain.vo.WrongImageVo;
import org.dromara.ai.service.IWrongImageService;
import org.dromara.common.core.domain.R;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;
import org.springframework.web.bind.annotation.*;

/**
 *
 *误识别图片控制器
 *  @author: wang jun
 *  @Date: 2025/12/11
 *
 */
@RequiredArgsConstructor
@RestController
@RequestMapping("/wrongImage")
public class WrongImageController {

    private final IWrongImageService wrongImageService;

    /**
     * 误识别图片列表
     *  @author: wang jun
     *  @Date: 2025/12/11
     *
     */
    @GetMapping("/list")
    public TableDataInfo<WrongImageVo> list(WrongImageListBo wrongImageListBo, PageQuery pageQuery){
       return wrongImageService.list(wrongImageListBo,pageQuery);
    }
    /**
     * 删除误识别图片
     *  @author: wang jun
     *  @Date: 2025/12/11
     *
     */
    @DeleteMapping("/del")
    public R del(@RequestParam("wrongImageId")Long wrongImageId){
        wrongImageService.del(wrongImageId);
        return R.ok();
    }

    /**
     * 修改误识别图片
     *  @author: wang jun
     *  @Date: 2025/12/11
     *
     */
    @PostMapping("/edit")
    public R edit(@RequestBody WrongImageBo wrongImageBo){
        wrongImageService.edit(wrongImageBo);
        return R.ok();
    }

    /**
     *  误识别图片下载
     *  @author: wang jun
     *  @Date: 2025/12/12
     */
    @GetMapping("/downToZip")
    public R downToZip(WrongImageListBo wrongImageListBo, HttpServletResponse response){
        wrongImageService.downToZip(wrongImageListBo,response);
        return R.ok();
    }

}

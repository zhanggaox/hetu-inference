package org.dromara.ai.service;

import jakarta.servlet.http.HttpServletResponse;
import org.dromara.ai.domain.bo.PushWrongImageBo;
import org.dromara.ai.domain.bo.WrongImageBo;
import org.dromara.ai.domain.bo.WrongImageListBo;
import org.dromara.ai.domain.vo.WrongImageVo;
import org.dromara.common.mybatis.core.page.PageQuery;
import org.dromara.common.mybatis.core.page.TableDataInfo;

/**
 * WrongImageService
 *
 * @author zhanggaoxue
 * @since 2025-12-11  11:06:31
 */
public interface IWrongImageService {
    /**
     * 推送错误图片
     */
    void pushImage(PushWrongImageBo bo);

    TableDataInfo<WrongImageVo> list(WrongImageListBo wrongImageListBo, PageQuery pageQuery);

    void del(Long wrongImageId);

    void edit(WrongImageBo wrongImageBo);

    void downToZip(WrongImageListBo wrongImageListBo, HttpServletResponse response);
}

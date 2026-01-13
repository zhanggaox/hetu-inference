package org.dromara.ai.mapper;

import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.dromara.ai.domain.WrongImage;
import org.dromara.ai.domain.bo.WrongImageListBo;
import org.dromara.ai.domain.vo.WrongImageVo;
import org.dromara.common.mybatis.core.mapper.BaseMapperPlus;

import java.util.List;

/**
 * WrongImageMapper
 *
 * @author zhanggaoxue
 * @since 2025-12-11  11:08:24
 */
@Mapper
@InterceptorIgnore(dataPermission = "true", tenantLine = "true")
public interface WrongImageMapper extends BaseMapperPlus<WrongImage, WrongImageVo> {
    Page<WrongImageVo> listPage(@Param("bo") WrongImageListBo wrongImageListBo,@Param("page") Page<WrongImageVo> page);

    List<WrongImageVo> list(@Param("bo")WrongImageListBo wrongImageListBo);
}

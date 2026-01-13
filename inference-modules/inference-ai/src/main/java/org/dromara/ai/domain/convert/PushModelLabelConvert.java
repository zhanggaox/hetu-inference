package org.dromara.ai.domain.convert;

import io.github.linpeilie.BaseMapper;
import org.dromara.ai.domain.Label;
import org.dromara.ai.domain.bo.ModelBo;
import org.mapstruct.Mapper;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;

/**
 * PushModelLabelConvert
 *
 * @author zhanggaoxue
 * @since 2025-10-30  15:45:10
 */
@Mapper(componentModel = MappingConstants.ComponentModel.SPRING, unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface PushModelLabelConvert extends BaseMapper<ModelBo.PushModelLabel, Label> {
}

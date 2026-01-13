package org.dromara.ai.domain;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.core.type.TypeReference;
import lombok.Data;
import org.dromara.common.core.utils.StringUtils;
import org.dromara.common.json.utils.JsonUtils;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

/**
 * MinioStorage
 *
 * @author zhanggaoxue
 * @since 2025-08-19  10:48:32
 */
@Data
@TableName("ai_minio_storage")
public class MinioStorage implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(value = "storage_id", type = IdType.ASSIGN_ID)
    private Long storageId;

    private String cameraId;

    private String bucketName;

    private String objectName;

    private String contentType;

    private Long fileSize;

    private String etag;

    private String storageClass;

    private String metadata;

    private Boolean processed;

    @TableField(fill = FieldFill.INSERT)
    private Date createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Date updateTime;

    public Map<String, String> getMetadataMap() {
        if (StringUtils.isBlank(metadata)) {
            return new HashMap<>();
        }
        return JsonUtils.parseObject(metadata, new TypeReference<Map<String, String>>() {
        });
    }

    public void setMetadataMap(Map<String, String> metadata) {
        this.metadata = JsonUtils.toJsonString(metadata);
    }
}

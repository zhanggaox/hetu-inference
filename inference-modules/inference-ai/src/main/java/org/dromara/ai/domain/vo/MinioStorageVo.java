package org.dromara.ai.domain.vo;

import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.MinioStorage;

import java.io.Serial;
import java.io.Serializable;

/**
 * MinioStorageVo
 *
 * @author zhanggaoxue
 * @since 2025-08-19  10:48:32
 */
@Data
@AutoMapper(target = MinioStorage.class)
public class MinioStorageVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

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

}

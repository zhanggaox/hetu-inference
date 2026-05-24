package org.dromara.ai.domain.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.github.linpeilie.annotations.AutoMapper;
import lombok.Data;
import org.dromara.ai.domain.PtTestFileResult;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * PT测试文件结果视图对象
 *
 * @author zhanggaoxue
 * @since 2026-04-13
 */
@Data
@AutoMapper(target = PtTestFileResult.class)
public class PtTestFileResultVo implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private Long resultId;

    private Long taskId;

    private String filePath;

    private String fileName;

    private String status;

    private Integer gpuId;

    private Integer totalDetections;

    private Float elapsedSeconds;

    private String errorMessage;

    private String detectionJson;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date processTime;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private Date createTime;
}

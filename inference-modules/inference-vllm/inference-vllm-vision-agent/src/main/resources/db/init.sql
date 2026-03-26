CREATE TABLE `ai_vllm_detect_task`
(
    `task_id`         bigint                                                       NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `business_id`     varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '下游唯一ID',
    `prompt`          longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '提示词',
    `task_status`     tinyint                                                      NOT NULL DEFAULT '0' COMMENT '任务状态: PENDING,PROCESSING,COMPLETED,FAILED',
    `detect_type`     tinyint                                                      NOT NULL DEFAULT '0' COMMENT '检测类型: 0-图片检测, 1-视频检测',
    `callback_url`    varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci         DEFAULT NULL COMMENT '回调URL',
    `retry_count`     int                                                                   DEFAULT '0' COMMENT '重试次数',
    `next_retry_time` datetime                                                              DEFAULT NULL COMMENT '下次重试时间',
    `create_time`     datetime                                                     NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`     datetime                                                     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `ext1`            varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '扩展字段1',
    `ext2`            varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '扩展字段2',
    PRIMARY KEY (`task_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='VLLM检测任务表';


CREATE TABLE `ai_vllm_detect_task_line`
(
    `task_line_id`                  bigint   NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `task_id`                       bigint   NOT NULL COMMENT '关联任务ID',
    `original_image_url`            varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '原始图片URL',
    `comparison_image_url`          varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '对比图URL',
    `local_image_oss_id`            bigint                                                        DEFAULT NULL COMMENT '本地图片URL',
    `comparison_local_image_oss_id` bigint                                                        DEFAULT NULL COMMENT '本地对比图片URL',
    `traceability_image_oss_id`     bigint                                                        DEFAULT NULL COMMENT '溯源图片URL',
    `processed_image_oss_id`        bigint                                                        DEFAULT NULL COMMENT '处理后的图片URL',
    `error_message`                 text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '错误信息',
    `analysis_result`               json                                                          DEFAULT NULL COMMENT '分析结果',
    `callback_result`               json                                                          DEFAULT NULL COMMENT '回调结果',
    `response_result`               json                                                          DEFAULT NULL COMMENT '响应结果',
    `create_time`                   datetime NOT NULL                                             DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`                   datetime NOT NULL                                             DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`task_line_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='VLLM检测任务明细表';

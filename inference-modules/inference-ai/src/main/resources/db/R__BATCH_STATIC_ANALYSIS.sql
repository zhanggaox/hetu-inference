-- 批量静态分析任务表
DROP TABLE IF EXISTS ai_batch_static_task;
CREATE TABLE `ai_batch_static_task`
(
    `batch_task_id`   bigint                                                         NOT NULL COMMENT '主键 ID',
    `task_name`       varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci           DEFAULT NULL COMMENT '任务名称',
    `camera_id`       varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci   NOT NULL COMMENT '摄像头 ID',
    `zip_file_url`    varchar(1000) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT 'ZIP 压缩包 URL',
    `file_count`      int                                                                     DEFAULT 0 COMMENT '压缩包内文件数量',
    `processed_count` int                                                                     DEFAULT 0 COMMENT '已处理文件数量',
    `success_count`   int                                                                     DEFAULT 0 COMMENT '成功数量',
    `failed_count`    int                                                                     DEFAULT 0 COMMENT '失败数量',
    `batch_status`    tinyint                                                        NOT NULL DEFAULT 0 COMMENT '任务状态：0-待处理，1-处理中，2-完成，3-失败',
    `error_message`   text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '错误信息',
    `create_time`     datetime                                                       NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`     datetime                                                       NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `del_flag`        char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci                DEFAULT '0' COMMENT '逻辑删除',
    PRIMARY KEY (`batch_task_id`) USING BTREE,
    KEY               `idx_camera_id` (`camera_id`) USING BTREE,
    KEY               `idx_batch_status` (`batch_status`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='批量静态分析任务表';

-- 批量任务子项表 (记录每个文件的处理情况)
DROP TABLE IF EXISTS ai_batch_static_task_item;
CREATE TABLE `ai_batch_static_task_item`
(
    `item_id`         bigint                                                         NOT NULL AUTO_INCREMENT COMMENT '主键 ID',
    `batch_task_id`   bigint                                                         NOT NULL COMMENT '批量任务 ID',
    `camera_id`       varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci   NOT NULL COMMENT '摄像头 ID',
    `file_name`       varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci  NOT NULL COMMENT '文件名',
    `file_type`       tinyint                                                        NOT NULL COMMENT '文件类型：0-图片，1-视频',
    `file_url`        varchar(1000) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL COMMENT '文件 URL',
    `frame_count`     int                                                                     DEFAULT 0 COMMENT '视频帧数 (仅视频类型)',
    `processed_count` int                                                                     DEFAULT 0 COMMENT '已处理帧数 (仅视频类型)',
    `item_status`     tinyint                                                        NOT NULL DEFAULT 0 COMMENT '处理状态：0-待处理，1-处理中，2-成功，3-失败',
    `error_message`   text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '错误信息',
    `retry_count`     int                                                                     DEFAULT 0 COMMENT '重试次数',
    `next_retry_time` datetime                                                                DEFAULT NULL COMMENT '下次重试时间',
    `create_time`     datetime                                                       NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`     datetime                                                       NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`item_id`) USING BTREE,
    KEY               `idx_batch_task_id` (`batch_task_id`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='批量任务子项表';

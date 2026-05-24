-- PT权重文件测试任务表
DROP TABLE IF EXISTS ai_pt_test_task;
CREATE TABLE `ai_pt_test_task`
(
    `task_id`           bigint                                                        NOT NULL COMMENT '主键ID',
    `task_name`         varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci          DEFAULT NULL COMMENT '任务名称',

    -- 媒体文件相关
    `media_source_path` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '媒体源文件夹路径（Python侧自主处理不同类型的文件）',

    -- 模型相关
    `model_path`        varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Py模型文件(.pt)绝对路径',
    `model_name`        varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci          DEFAULT NULL COMMENT '模型名称',

    -- 推理参数（对应 proto InferRequest）
    `imgsz`             int                                                                    DEFAULT 1280 COMMENT '输入图像尺寸（32的倍数）',
    `conf`              float                                                                  DEFAULT 0.5 COMMENT '置信度阈值 (0,1)',
    `iou`               float                                                                  DEFAULT 0.2 COMMENT 'NMS IOU阈值 (0,1)',
    `max_det`           int                                                                    DEFAULT 10 COMMENT '单帧最多检测目标数',
    `save_result`       tinyint                                                                DEFAULT 1 COMMENT '是否保存带标注的结果图像/视频 0-否 1-是',
    `save_txt`          tinyint                                                                DEFAULT 0 COMMENT '是否保存YOLO格式txt检测结果 0-否 1-是',
    `stream_mode`       tinyint                                                                DEFAULT 0 COMMENT '是否流式逐帧推理 0-否 1-是',
    `verbose`           tinyint                                                                DEFAULT 0 COMMENT '是否打印逐帧推理日志 0-否 1-是',
    `video_resize_width` int                                                                   DEFAULT -1 COMMENT '视频宽度超过此值时缩小，-1表示禁用',

    -- GPU调度
    `gpu_ids`           varchar(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci          DEFAULT NULL COMMENT '使用的GPU编号列表，逗号分隔，如"0,1,4,7"',

    -- 输出相关
    `output_dir`        varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci          DEFAULT NULL COMMENT '推理结果保存根路径',

    -- 任务状态
    `status`            tinyint                                                       NOT NULL DEFAULT 0 COMMENT '任务状态 0-待处理 1-处理中 2-已完成 3-失败 4-已取消',
    `progress`          int                                                           NOT NULL DEFAULT 0 COMMENT '处理进度百分比 0-100',
    `total_files`       int                                                           NOT NULL DEFAULT 0 COMMENT '总文件数',
    `processed_files`   int                                                           NOT NULL DEFAULT 0 COMMENT '已处理文件数',
    `success_files`     int                                                           NOT NULL DEFAULT 0 COMMENT '成功处理文件数',
    `failed_files`      int                                                           NOT NULL DEFAULT 0 COMMENT '失败处理文件数',

    -- 结果信息
    `summary_json`      longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '完整推理结果JSON字符串',
    `error_message`     text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '错误信息',

    -- 时间信息
    `start_time`        datetime                                                               DEFAULT NULL COMMENT '开始处理时间',
    `end_time`          datetime                                                               DEFAULT NULL COMMENT '结束处理时间',
    `elapsed_seconds`   float                                                                  DEFAULT NULL COMMENT '总耗时（秒）',

    -- 审计字段
    `create_by`         varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci           DEFAULT '' COMMENT '创建者',
    `create_time`       datetime                                                               DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_by`         varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci           DEFAULT '' COMMENT '更新者',
    `update_time`       datetime                                                               DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    `del_flag`          char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci               DEFAULT '0' COMMENT '删除标志 0-存在 2-删除',
    `remark`            varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci          DEFAULT NULL COMMENT '备注',

    PRIMARY KEY (`task_id`) USING BTREE,
    KEY `idx_status` (`status`) USING BTREE,
    KEY `idx_create_time` (`create_time`) USING BTREE,
    KEY `idx_model_path` (`model_path`(255)) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci ROW_FORMAT=DYNAMIC COMMENT='Pt权重文件测试任务表';

-- PT测试任务详细结果表（用于存储每个文件的详细推理结果）
DROP TABLE IF EXISTS ai_pt_test_file_result;
CREATE TABLE `ai_pt_test_file_result`
(
    `result_id`         bigint                                                        NOT NULL COMMENT '主键ID',
    `task_id`           bigint                                                        NOT NULL COMMENT '关联任务ID',

    -- 文件信息
    `file_path`         varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '文件路径',
    `file_name`         varchar(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci          DEFAULT NULL COMMENT '文件名',

    -- 推理结果
    `status`            varchar(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci  NOT NULL DEFAULT 'pending' COMMENT '处理状态 pending/ok/error',
    `gpu_id`            int                                                           NOT NULL DEFAULT -1 COMMENT '使用的GPU编号，CPU时为-1',
    `total_detections`  int                                                           NOT NULL DEFAULT 0 COMMENT '检测到的目标总数',
    `elapsed_seconds`   float                                                                  DEFAULT NULL COMMENT '本文件推理耗时（秒）',
    `error_message`     text CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '错误信息',

    -- 检测结果详情（可选，存储检测框等信息）
    `detection_json`    longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci COMMENT '检测结果JSON详情',

    -- 时间信息
    `process_time`      datetime                                                               DEFAULT NULL COMMENT '处理完成时间',
    `create_time`       datetime                                                               DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',

    PRIMARY KEY (`result_id`) USING BTREE,
    KEY `idx_task_id` (`task_id`) USING BTREE,
    KEY `idx_status` (`status`) USING BTREE,
    UNIQUE KEY `uk_task_file` (`task_id`, `file_path`(255)) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci ROW_FORMAT=DYNAMIC COMMENT='Pt测试任务文件详细结果表';

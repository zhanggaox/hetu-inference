-- 数据回流任务表
DROP TABLE IF EXISTS ai_data_reflow_task;
CREATE TABLE `ai_data_reflow_task` (
    `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `model_ids` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '包含的模型IDs,逗号分隔',
    `task_status` tinyint NOT NULL DEFAULT '0' COMMENT '作业状态: 0-待处理 1-处理中 2-已完成 3-失败',
    `is_processed` char(1) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT '0' COMMENT '是否已处理: 0-未处理 1-已处理',
    `file_save_path` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '文件保存路径',
    `start_time` datetime DEFAULT NULL COMMENT '数据统计开始时间(前一天6点)',
    `end_time` datetime DEFAULT NULL COMMENT '数据统计结束时间(当天6点)',
    `total_logs` int DEFAULT '0' COMMENT '总日志数量',
    `processed_logs` int DEFAULT '0' COMMENT '已处理日志数量',
    `success_logs` int DEFAULT '0' COMMENT '成功处理的日志数量',
    `failed_logs` int DEFAULT '0' COMMENT '失败的日志数量',
    `error_message` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci COMMENT '错误信息',
    `retry_count` int DEFAULT '0' COMMENT '重试次数',
    `next_retry_time` datetime DEFAULT NULL COMMENT '下次重试时间',
    `execute_start_time` datetime DEFAULT NULL COMMENT '任务开始执行时间',
    `execute_end_time` datetime DEFAULT NULL COMMENT '任务结束时间',
    `duration_ms` bigint DEFAULT NULL COMMENT '耗时（毫秒）',
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`id`) USING BTREE,
    KEY `idx_task_status` (`task_status`) USING BTREE,
    KEY `idx_create_time` (`create_time`) USING BTREE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC COMMENT='数据回流任务表';

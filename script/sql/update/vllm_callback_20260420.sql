-- VLLM检测任务表增加回调相关字段
-- 执行时间: 2026-04-20

ALTER TABLE `ai_vllm_detect_task`
    ADD COLUMN `caller_type` tinyint DEFAULT '0' COMMENT '调用方类型: 0-平台内部, 1-外部平台' AFTER `callback_url`,
    ADD COLUMN `caller_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '调用方ID（用户ID或应用ID）' AFTER `caller_type`,
    ADD COLUMN `task_source` tinyint DEFAULT '0' COMMENT '任务来源: 0-手动上传, 1-URL调用' AFTER `caller_id`,
    ADD COLUMN `total_count` int DEFAULT '0' COMMENT '总图片数量' AFTER `next_retry_time`,
    ADD COLUMN `completed_count` int DEFAULT '0' COMMENT '已完成数量' AFTER `total_count`,
    ADD COLUMN `error_count` int DEFAULT '0' COMMENT '失败数量' AFTER `completed_count`,
    ADD COLUMN `complete_time` datetime DEFAULT NULL COMMENT '任务完成时间' AFTER `error_count`,
    ADD COLUMN `external_session_id` varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '外部平台会话ID' AFTER `complete_time`,
    ADD COLUMN `selected_tags` text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '用户选择的标签列表（JSON格式）' AFTER `external_session_id`,
    ADD COLUMN `callback_result` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '回调结果（JSON格式）' AFTER `selected_tags`,
    ADD COLUMN `response_result` longtext CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '响应结果（JSON格式）' AFTER `callback_result`;

-- 添加索引
ALTER TABLE `ai_vllm_detect_task`
    ADD INDEX `idx_business_id` (`business_id`) USING BTREE,
    ADD INDEX `idx_external_session_id` (`external_session_id`) USING BTREE,
    ADD INDEX `idx_create_time` (`create_time`) USING BTREE;

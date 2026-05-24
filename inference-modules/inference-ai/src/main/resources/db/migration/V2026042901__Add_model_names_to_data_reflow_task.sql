-- 为 ai_data_reflow_task 表添加模型名称和版本名称字段
ALTER TABLE `ai_data_reflow_task`
    ADD COLUMN `model_names` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '包含的模型Names,逗号分隔' AFTER `model_ids`,
    ADD COLUMN `model_version_names` varchar(500) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci DEFAULT NULL COMMENT '包含的模型版本Names,逗号分隔' AFTER `model_names`;

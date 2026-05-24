ALTER TABLE `ai_wrong_image`
    ADD COLUMN `sample_type` tinyint NULL DEFAULT 1 COMMENT '样本类型 0-正样本 1-负样本' AFTER `model_version_id_list`;

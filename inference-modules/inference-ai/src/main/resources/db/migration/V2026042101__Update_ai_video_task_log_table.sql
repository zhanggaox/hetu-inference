-- 为 ai_video_task_log 表添加批处理任务ID字段
ALTER TABLE `ai_video_task_log`
    ADD COLUMN `batch_task_item_id` bigint DEFAULT NULL COMMENT '批处理任务ID' AFTER `original_result`;

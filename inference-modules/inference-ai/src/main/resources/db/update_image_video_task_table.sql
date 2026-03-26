ALTER TABLE `ai_video_processing_task`
    ADD COLUMN `file_url` varchar(255) NULL COMMENT '视频文件URL' AFTER `next_retry_time`,
ADD COLUMN `batch_task_item_id` bigint NULL COMMENT '批处理子任务ID' AFTER `file_url`;


ALTER TABLE `ai_image_processing_task`
    ADD COLUMN `batch_task_item_id` bigint NULL COMMENT '批处理子任务ID' AFTER `processed_image_name`;

-- inference-vllm-vision-agent 模块数据库表结构变更
-- 创建时间：2026-03-05
-- 说明：支持批量URL图片检测API和任务列表查询API

-- ============================
-- 1. ai_vllm_detect_task 表（主任务表）新增字段
-- ============================

ALTER TABLE ai_vllm_detect_task
ADD COLUMN caller_type VARCHAR(20) DEFAULT 'PLATFORM' COMMENT '调用方类型：PLATFORM-平台内部 / EXTERNAL-外部平台' AFTER prompt,
ADD COLUMN caller_id VARCHAR(64) DEFAULT NULL COMMENT '调用方ID（用户ID或应用ID）' AFTER caller_type,
ADD COLUMN task_source VARCHAR(20) DEFAULT 'MANUAL' COMMENT '任务来源：MANUAL-手动上传 / URL-URL调用' AFTER caller_id,
ADD COLUMN total_count INT DEFAULT 0 COMMENT '总图片数量' AFTER ext2,
ADD COLUMN completed_count INT DEFAULT 0 COMMENT '已完成数量' AFTER total_count,
ADD COLUMN error_count INT DEFAULT 0 COMMENT '失败数量' AFTER completed_count,
ADD COLUMN complete_time DATETIME DEFAULT NULL COMMENT '任务完成时间' AFTER error_count;


-- ============================
-- 2. ai_vllm_detect_task_line 表（任务明细表）新增字段
-- ============================

ALTER TABLE ai_vllm_detect_task_line
ADD COLUMN line_status INT DEFAULT 0 COMMENT '明细行状态：0-待处理 1-处理中 3-完成 4-失败' AFTER task_id,
ADD COLUMN detection_count INT DEFAULT 0 COMMENT '检测到的目标数量' AFTER analysis_result,
ADD COLUMN processing_time BIGINT DEFAULT NULL COMMENT '处理耗时（毫秒）' AFTER detection_count;


-- ============================
-- 3. 索引
-- ============================

CREATE INDEX idx_vllm_task_business_id ON ai_vllm_detect_task(business_id);
CREATE INDEX idx_vllm_task_caller_type ON ai_vllm_detect_task(caller_type);
CREATE INDEX idx_vllm_task_status ON ai_vllm_detect_task(task_status);
CREATE INDEX idx_vllm_task_create_time ON ai_vllm_detect_task(create_time);
CREATE INDEX idx_vllm_task_line_task_id ON ai_vllm_detect_task_line(task_id);
CREATE INDEX idx_vllm_task_line_status ON ai_vllm_detect_task_line(line_status);

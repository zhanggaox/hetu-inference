-- 场景告警去重配置表
CREATE TABLE IF NOT EXISTS `ai_scene_notify_dedup_config` (
  `id` BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  `scene_id` BIGINT NOT NULL COMMENT '场景ID',
  `enabled` TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否启用去重: 0-禁用, 1-启用',
  `expire_ms` BIGINT NOT NULL DEFAULT 1800000 COMMENT '已告警记忆时长(ms)',
  `pending_expire_ms` BIGINT NOT NULL DEFAULT 5000 COMMENT '并发保护窗口(ms)',
  `max_entries` INT NOT NULL DEFAULT 5000 COMMENT '每任务最大记录数',
  `tracker_type` VARCHAR(20) NOT NULL DEFAULT 'bytetrack' COMMENT 'Tracker类型: bytetrack|sort',
  `tracker_iou_threshold` DECIMAL(5,2) NOT NULL DEFAULT 0.30 COMMENT 'Tracker IoU阈值',
  `tracker_max_lost_frames` INT NOT NULL DEFAULT 60 COMMENT 'Tracker最大丢失帧数',
  `tracker_high_conf` DECIMAL(5,2) NOT NULL DEFAULT 0.50 COMMENT 'Tracker高置信度阈值',
  `tracker_low_conf` DECIMAL(5,2) NOT NULL DEFAULT 0.10 COMMENT 'Tracker低置信度阈值',
  `description` VARCHAR(500) DEFAULT NULL COMMENT '配置说明',
  `create_by` BIGINT DEFAULT NULL COMMENT '创建者',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_by` BIGINT DEFAULT NULL COMMENT '更新者',
  `update_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_scene_id` (`scene_id`) COMMENT '场景ID唯一索引',
  KEY `idx_enabled` (`enabled`) COMMENT '启用状态索引'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='场景告警去重配置表';

-- 插入默认配置示例（可选）
-- INSERT INTO `ai_scene_notify_dedup_config` 
-- (`scene_id`, `enabled`, `expire_ms`, `pending_expire_ms`, `max_entries`, 
--  `tracker_type`, `tracker_iou_threshold`, `tracker_max_lost_frames`, 
--  `tracker_high_conf`, `tracker_low_conf`, `description`) 
-- VALUES 
-- (1998663440273035265, 1, 3600000, 3000, 10000, 
--  'sort', 0.40, 30, 0.60, 0.15, '安全帽检测-长记忆周期'),
-- (1998663440273035266, 0, 1800000, 5000, 5000, 
--  'bytetrack', 0.30, 60, 0.50, 0.10, '区域入侵-关闭去重'),
-- (1998663440273035267, 1, 600000, 2000, 3000, 
--  'bytetrack', 0.25, 90, 0.45, 0.08, '烟火检测-快速重置');

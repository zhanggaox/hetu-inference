-- 如果数据库不存在 ai_plugin_idp 表，则创建
CREATE TABLE IF NOT EXISTS `ai_plugin_idp`
(
    `idp_id`      bigint      NOT NULL AUTO_INCREMENT COMMENT '主键ID',
    `camera_id`   varchar(64) NOT NULL COMMENT '摄像头ID',
    `fence_info`  json                 DEFAULT NULL COMMENT '多边形信息',
    `create_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time` datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (`idp_id`),
    KEY           `idx_camera` (`camera_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='人员闯入信息表';

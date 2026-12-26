-- MySQL 8.4：先执行 20261125/01_create_raw_collection_tables.sql 和 20261212_01_upgrade_raw_collection.sql。
-- 在暂停采集时整份执行；已有业务状态及原始记录保留。注册数据由后端扫描写入。
USE med_knowledge_graph;
SET NAMES utf8mb4;

DROP PROCEDURE IF EXISTS medkg_register_collectors_20261212;
DELIMITER $$
CREATE PROCEDURE medkg_register_collectors_20261212()
BEGIN
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns
                   WHERE table_schema = DATABASE() AND table_name = 'medkg_collector'
                     AND column_name = 'file_status') THEN
        ALTER TABLE medkg_collector
            ADD COLUMN file_status ENUM('NORMAL','MISSING','INVALID') NOT NULL DEFAULT 'MISSING'
                COMMENT '最近扫描结果：正常、缺失、无效或冲突' AFTER collector_status,
            ADD COLUMN last_scan_time DATETIME NULL COMMENT '最近一次完整扫描时间' AFTER file_status,
            ADD COLUMN manifest_hash BINARY(32) NULL COMMENT '最近有效 manifest.json 的 SHA-256' AFTER last_scan_time,
            ADD COLUMN file_error VARCHAR(512) NULL COMMENT '文件缺失或校验失败原因' AFTER manifest_hash;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns
                   WHERE table_schema = DATABASE() AND table_name = 'medkg_raw_batch'
                     AND column_name = 'heartbeat_at') THEN
        ALTER TABLE medkg_raw_batch
            ADD COLUMN heartbeat_at DATETIME NULL COMMENT '后台执行心跳，识别服务异常退出的批次' AFTER started_at,
            ADD INDEX idx_collection_active (collector_id, batch_status, heartbeat_at);
    END IF;
END$$
DELIMITER ;
CALL medkg_register_collectors_20261212();
DROP PROCEDURE medkg_register_collectors_20261212;

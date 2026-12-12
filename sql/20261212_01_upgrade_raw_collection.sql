-- 采集器管理升级，适用于已执行 20261125/01_create_raw_collection_tables.sql 的 MySQL 8.4 库。
-- 在暂停采集写入后整份执行。MySQL DDL 会隐式提交，各阶段以表名或字段判断进度，可中断后重跑。
-- 仅迁移四张业务表。发现阶段的异常摘要记在批次，单件异常记在原件 last_error。
USE med_knowledge_graph;
SET NAMES utf8mb4;

DROP PROCEDURE IF EXISTS medkg_upgrade_collection_20261212;
DELIMITER $$
CREATE PROCEDURE medkg_upgrade_collection_20261212()
BEGIN
    DECLARE old_entry_exists INT DEFAULT 0;
    DECLARE collector_exists INT DEFAULT 0;

    SELECT COUNT(*) INTO old_entry_exists FROM information_schema.tables
    WHERE table_schema = DATABASE() AND table_name = 'medkg_raw_entry';
    SELECT COUNT(*) INTO collector_exists FROM information_schema.tables
    WHERE table_schema = DATABASE() AND table_name = 'medkg_collector';

    IF old_entry_exists + collector_exists <> 1 OR
       (SELECT COUNT(*) FROM information_schema.tables
        WHERE table_schema = DATABASE()
          AND table_name IN ('medkg_raw_source', 'medkg_raw_batch', 'medkg_raw_item')) <> 3 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '请核对原始采集表，旧入口表和采集器表须且只能存在一张';
    END IF;

    -- 1. 原有来源默认启用，单个采集器另有独立开关。
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns
                   WHERE table_schema = DATABASE() AND table_name = 'medkg_raw_source'
                     AND column_name = 'source_status') THEN
        ALTER TABLE medkg_raw_source
            ADD COLUMN source_status ENUM('ENABLED', 'DISABLED') NOT NULL DEFAULT 'ENABLED'
                COMMENT '来源状态，停用时禁止启动该来源的采集器' AFTER source_name;
    END IF;

    -- 2. 入口原地升级。保留自增主键和原配置，已有批次仍引用原来的行。
    IF old_entry_exists = 1 THEN
        RENAME TABLE medkg_raw_entry TO medkg_collector;
    END IF;

    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = DATABASE() AND table_name = 'medkg_collector'
                 AND column_name = 'entry_id') THEN
        -- 外键列单独原地改名，MySQL 同步维护引用，避免与需要重建表的变更混用。
        ALTER TABLE medkg_collector RENAME COLUMN entry_id TO collector_id, ALGORITHM=INPLACE;
    END IF;

    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = DATABASE() AND table_name = 'medkg_collector'
                 AND column_name = 'entry_code') THEN
        ALTER TABLE medkg_collector
            MODIFY COLUMN collector_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '采集器ID',
            CHANGE COLUMN entry_name collector_name VARCHAR(128) NOT NULL COMMENT '采集器名称',
            CHANGE COLUMN usage_note description VARCHAR(1000) NULL COMMENT '采集范围、使用条件和说明',
            CHANGE COLUMN entry_code legacy_entry_code VARCHAR(64) NULL COMMENT '迁移前的入口编码',
            CHANGE COLUMN entry_url legacy_entry_url TEXT NULL COMMENT '迁移前的起始地址，仅供追溯',
            CHANGE COLUMN entry_type legacy_entry_type ENUM('PAGE', 'API', 'FILE') NULL COMMENT '迁移前的入口类型',
            CHANGE COLUMN expected_format legacy_expected_format VARCHAR(32) NULL COMMENT '迁移前的预期格式',
            CHANGE COLUMN entry_status legacy_entry_status ENUM('PENDING', 'ENABLED', 'DISABLED') NULL
                COMMENT '迁移前的入口状态',
            ADD COLUMN collector_code VARCHAR(64) NULL COMMENT '全局唯一的采集器编码' AFTER source_id,
            ADD COLUMN module_name VARCHAR(255) NULL COMMENT '已注册的 Python 模块全名' AFTER collector_name,
            ADD COLUMN collector_version VARCHAR(32) NULL COMMENT '采集器发布版本' AFTER module_name,
            ADD COLUMN collector_status ENUM('PENDING', 'ENABLED', 'DISABLED') NOT NULL DEFAULT 'PENDING'
                COMMENT '待确认、启用、停用' AFTER collector_version,
            ADD COLUMN remark VARCHAR(500) NULL COMMENT '管理备注' AFTER description,
            RENAME INDEX uk_raw_entry_code TO uk_collector_legacy_entry,
            ADD UNIQUE KEY uk_collector_code (collector_code),
            ADD KEY idx_collector_source_status (source_id, collector_status),
            COMMENT = '医学原始资料采集器';
    END IF;

    -- 旧入口按来源唯一，采集器编码全局唯一。只为单入口且来源编码明确的记录匹配模块。
    -- 多入口或未知来源保留每个历史 ID，使用独立的迁移编码，待核定实际采集器后再启用。
    -- 原栏目采集升级为自动遍历，旧停用状态保留，其余旧入口待确认范围。
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = DATABASE() AND table_name = 'medkg_collector'
                 AND column_name = 'collector_code' AND is_nullable = 'YES') THEN
        UPDATE medkg_collector AS c
        JOIN medkg_raw_source AS s ON s.source_id = c.source_id
        JOIN (SELECT source_id, COUNT(*) AS entry_count FROM medkg_collector GROUP BY source_id) AS stats
            ON stats.source_id = c.source_id
        SET c.collector_code = CASE
                WHEN stats.entry_count = 1 AND s.source_code = 'china_cdc' THEN 'china_cdc_health'
                WHEN stats.entry_count = 1 AND s.source_code IN
                     ('who', 'nhc', 'futian', 'fujian', 'wikidata', 'zhwiki', 'opencmkg', 'cblue', 'taiwan')
                    THEN LOWER(s.source_code)
                ELSE CONCAT('legacy_entry_', c.collector_id)
            END,
            c.module_name = CASE
                WHEN stats.entry_count = 1 AND s.source_code IN
                     ('china_cdc', 'who', 'nhc', 'futian', 'fujian', 'wikidata', 'zhwiki', 'opencmkg', 'cblue', 'taiwan')
                    THEN CONCAT('medkg_collectors.sources.', LOWER(s.source_code))
                ELSE NULL
            END,
            c.collector_status = IF(c.legacy_entry_status = 'DISABLED', 'DISABLED', 'PENDING'),
            c.update_time = c.update_time
        WHERE c.collector_code IS NULL;

        ALTER TABLE medkg_collector
            MODIFY COLUMN collector_code VARCHAR(64) NOT NULL COMMENT '全局唯一的采集器编码',
            ADD CONSTRAINT ck_collector_enabled_module CHECK (
                collector_status <> 'ENABLED' OR (module_name IS NOT NULL AND CHAR_LENGTH(TRIM(module_name)) > 0)
            );
    END IF;

    -- 3. 每个批次对应一次进程运行。创建批次时尚无 run_id，旧批次缺少的运行指标也保留 NULL。
    IF EXISTS (SELECT 1 FROM information_schema.columns
               WHERE table_schema = DATABASE() AND table_name = 'medkg_raw_batch'
                 AND column_name = 'entry_id') THEN
        ALTER TABLE medkg_raw_batch RENAME COLUMN entry_id TO collector_id, ALGORITHM=INPLACE;
    END IF;

    IF NOT EXISTS (SELECT 1 FROM information_schema.columns
                   WHERE table_schema = DATABASE() AND table_name = 'medkg_raw_batch'
                     AND column_name = 'run_id') THEN
        ALTER TABLE medkg_raw_batch
            MODIFY COLUMN collector_id BIGINT UNSIGNED NOT NULL COMMENT '本批次使用的采集器ID',
            RENAME INDEX idx_raw_batch_entry_time TO idx_raw_batch_collector_time,
            ADD COLUMN run_id CHAR(32) CHARACTER SET ascii COLLATE ascii_bin NULL
                COMMENT 'Python 本次运行的 UUID 十六进制值' AFTER batch_no,
            ADD COLUMN collector_version VARCHAR(32) NULL COMMENT '启动时的采集器版本快照' AFTER run_id,
            ADD COLUMN trigger_by VARCHAR(64) NULL COMMENT '触发人或调度任务标识' AFTER trigger_type,
            ADD COLUMN scopes_discovered INT UNSIGNED NULL COMMENT '已发现的采集范围数' AFTER batch_status,
            ADD COLUMN scopes_completed INT UNSIGNED NULL COMMENT '已完成遍历的范围数' AFTER scopes_discovered,
            ADD COLUMN traversal_completed TINYINT UNSIGNED NULL COMMENT '遍历结果，0未完成，1已完成，NULL未知'
                AFTER scopes_completed,
            ADD COLUMN fetched_count BIGINT UNSIGNED NULL COMMENT 'Python 交付原件数，对应 fetched'
                AFTER traversal_completed,
            ADD COLUMN stored_count BIGINT UNSIGNED NULL COMMENT '批次结束时由平台按 STORED 明细汇总的入库数'
                AFTER fetched_count,
            ADD COLUMN item_failures BIGINT UNSIGNED NULL COMMENT 'Python 下载或校验失败数' AFTER stored_count,
            ADD COLUMN discovery_failures BIGINT UNSIGNED NULL COMMENT '栏目或分页发现失败数' AFTER item_failures,
            ADD COLUMN exit_code INT NULL COMMENT 'Python 进程退出码' AFTER discovery_failures,
            ADD UNIQUE KEY uk_raw_batch_run (run_id),
            ADD CONSTRAINT ck_raw_batch_traversal CHECK (traversal_completed IN (0, 1)),
            ADD CONSTRAINT ck_raw_batch_scopes CHECK (scopes_completed <= scopes_discovered);
    END IF;

    -- 4. 原件保留原请求去重键、父子关系、内容校验和 OSS 约束。
    IF NOT EXISTS (SELECT 1 FROM information_schema.columns
                   WHERE table_schema = DATABASE() AND table_name = 'medkg_raw_item'
                     AND column_name = 'quality_warning') THEN
        ALTER TABLE medkg_raw_item
            ADD COLUMN parent_origin_url TEXT NULL COMMENT '首次发现该附件的父页面地址' AFTER parent_item_id,
            ADD COLUMN category VARCHAR(255) NULL COMMENT '来源栏目或数据集范围' AFTER title,
            ADD COLUMN record_count BIGINT UNSIGNED NULL COMMENT '原件内部记录总数，未知时为空' AFTER content_type,
            ADD COLUMN quality_warning JSON NULL COMMENT '可疑记录数量和样例序号等质量提示' AFTER record_count,
            ADD COLUMN stored_at DATETIME NULL COMMENT 'OSS 保存和数据库登记均成功的时间' AFTER fetched_at;
    END IF;

    -- 仅补齐可从既有数据推导的值，原件历史入库时间及 Python 运行指标不作猜测。
    UPDATE medkg_raw_item AS child
    JOIN medkg_raw_item AS parent ON parent.batch_id = child.batch_id AND parent.item_id = child.parent_item_id
    SET child.parent_origin_url = parent.origin_url, child.update_time = child.update_time
    WHERE child.parent_origin_url IS NULL AND child.parent_item_id IS NOT NULL;

    UPDATE medkg_raw_batch AS b
    LEFT JOIN (SELECT batch_id, COUNT(*) AS stored_total FROM medkg_raw_item
               WHERE item_status = 'STORED' GROUP BY batch_id) AS totals ON totals.batch_id = b.batch_id
    SET b.stored_count = COALESCE(totals.stored_total, 0)
    WHERE b.stored_count IS NULL AND b.batch_status IN ('SUCCESS', 'PARTIAL', 'FAILED', 'CANCELLED');
END$$
DELIMITER ;

CALL medkg_upgrade_collection_20261212();
DROP PROCEDURE medkg_upgrade_collection_20261212;

SELECT collector_id, source_id, collector_code, collector_name, module_name, collector_status
FROM medkg_collector ORDER BY collector_id;

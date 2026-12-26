-- 在数据管理菜单和采集业务表建好后执行。预览仅冻结目标，确认后才授权后台执行。
USE med_knowledge_graph;
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS medkg_raw_delete_task (
    task_id CHAR(32) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    user_id BIGINT NOT NULL COMMENT '发起用户',
    task_status ENUM('PREVIEW','QUEUED','CLEANING','DONE','FAILED') NOT NULL DEFAULT 'PREVIEW',
    item_ids JSON COMMENT '预览时冻结的去重 ID，完成数据库删除后释放',
    selected_count BIGINT UNSIGNED NOT NULL,
    related_count BIGINT UNSIGNED NOT NULL,
    cascade_delete BOOLEAN NOT NULL,
    delete_count BIGINT UNSIGNED NOT NULL,
    oss_delete_count BIGINT UNSIGNED NOT NULL DEFAULT 0,
    oss_retain_count BIGINT UNSIGNED NOT NULL DEFAULT 0,
    error_message VARCHAR(500),
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    KEY idx_delete_worker(task_status,created_at),
    KEY idx_delete_owner(user_id,created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='原件删除预览及异步执行记录';

CREATE TABLE IF NOT EXISTS medkg_oss_cleanup_task (
    id BIGINT UNSIGNED AUTO_INCREMENT PRIMARY KEY,
    task_id CHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    bucket_name VARCHAR(63) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    object_key VARCHAR(1023) COLLATE utf8mb4_bin NOT NULL,
    cleanup_status ENUM('PENDING','DELETED','RETAINED','FAILED') NOT NULL DEFAULT 'PENDING',
    attempts INT UNSIGNED NOT NULL DEFAULT 0,
    last_error VARCHAR(500),
    KEY idx_cleanup_progress(task_id,cleanup_status,id),
    CONSTRAINT fk_cleanup_delete_task FOREIGN KEY(task_id) REFERENCES medkg_raw_delete_task(task_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='OSS 原件清理队列';

-- 对象引用通过 Bucket 和完整 Key 确认，前缀索引用于加速筛选。
SET @idx_sql = IF(EXISTS(SELECT 1 FROM information_schema.statistics WHERE table_schema=DATABASE()
    AND table_name='medkg_raw_item' AND index_name='idx_raw_oss_reference'),
    'SELECT 1', 'ALTER TABLE medkg_raw_item ADD INDEX idx_raw_oss_reference (oss_bucket,oss_object_key(128))');
PREPARE add_raw_index FROM @idx_sql;
EXECUTE add_raw_index;
DEALLOCATE PREPARE add_raw_index;

START TRANSACTION;
INSERT INTO sys_menu(menu_name,parent_id,order_num,path,menu_type,perms,create_by,create_time)
SELECT '删除原数据',p.menu_id,3,'#','F','collection:item:remove','admin',NOW()
FROM sys_menu p WHERE p.component='collection/items/index' AND p.menu_type='C'
AND NOT EXISTS (SELECT 1 FROM sys_menu f WHERE f.parent_id=p.menu_id AND f.perms='collection:item:remove');

INSERT INTO sys_role_menu(role_id,menu_id)
SELECT r.role_id,m.menu_id FROM sys_role r CROSS JOIN sys_menu m
WHERE r.role_id=1 AND r.role_key='admin' AND m.perms='collection:item:remove'
AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id=r.role_id AND rm.menu_id=m.menu_id);
COMMIT;

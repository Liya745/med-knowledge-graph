-- 医学知识库初始结构（MySQL 8.4）。仅建表，不导入数据或覆盖已有表。
-- 使用顺序：登记数据集和原始记录，建立类型字典，再生成实体、属性、关系及证据。
-- SHA-256 均保存 32 字节摘要。十六进制输入使用 UNHEX()，查看使用 HEX()。
USE med_knowledge_graph;
SET NAMES utf8mb4;

-- 1. 一个文件版本一条记录。同一数据集的不同文件可共享编码和版本。
CREATE TABLE IF NOT EXISTS medkg_kg_dataset (
    dataset_id      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '数据集文件ID',
    dataset_code    VARCHAR(64) NOT NULL COMMENT '数据集编码，例如 QA_MEDICAL_KG',
    dataset_name    VARCHAR(255) NOT NULL COMMENT '数据集名称',
    dataset_version VARCHAR(64) NOT NULL COMMENT '发布版本或快照编号',
    source_url      TEXT NOT NULL COMMENT '原始数据发布地址',
    file_name       VARCHAR(255) COLLATE utf8mb4_0900_bin NOT NULL COMMENT '文件名或包内相对路径',
    file_format     VARCHAR(32) NOT NULL COMMENT '实际格式，例如 JSONL、CSV',
    oss_bucket      VARCHAR(63) CHARACTER SET ascii COLLATE ascii_bin COMMENT '原件存储空间',
    oss_object_key  VARCHAR(1023) COLLATE utf8mb4_0900_bin COMMENT '原件对象路径',
    content_sha256  BINARY(32) NOT NULL COMMENT '原始文件内容摘要',
    record_count    BIGINT UNSIGNED COMMENT '原始记录总数，未统计时为空',
    license_info    TEXT COMMENT '授权范围、许可说明及署名要求',
    import_status   ENUM('PENDING','RUNNING','SUCCESS','PARTIAL','FAILED') NOT NULL DEFAULT 'PENDING' COMMENT '导入状态',
    description     TEXT COMMENT '文件说明及统计口径',
    create_time     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '登记时间',
    update_time     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (dataset_id),
    UNIQUE KEY uk_kg_dataset_version_file (dataset_code, dataset_version, file_name),
    KEY idx_kg_dataset_sha (content_sha256),
    CONSTRAINT ck_kg_dataset_oss CHECK (
        (oss_bucket IS NULL AND oss_object_key IS NULL) OR
        (oss_bucket IS NOT NULL AND oss_object_key IS NOT NULL AND LENGTH(oss_bucket) > 0 AND OCTET_LENGTH(oss_object_key) BETWEEN 1 AND 1023)
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='医学知识数据集文件版本';

-- 2. 保留原始行。medical.json 使用 _id.$oid 作为 external_id，重名记录分别登记。
CREATE TABLE IF NOT EXISTS medkg_kg_record (
    record_id      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '原始记录ID',
    dataset_id     BIGINT UNSIGNED NOT NULL COMMENT '所属文件版本',
    external_id    VARCHAR(128) COLLATE utf8mb4_0900_bin COMMENT '上游唯一编号，没有编号时为空',
    line_number    BIGINT UNSIGNED NOT NULL COMMENT '文件内记录序号，从1开始',
    record_name    VARCHAR(255) COMMENT '原始名称，异常记录可以为空',
    raw_content    JSON NOT NULL COMMENT '原始对象或原始字段数组，字节级原件在OSS保留',
    content_sha256 BINARY(32) NOT NULL COMMENT '解析前的原始记录摘要',
    process_status ENUM('PENDING','RUNNING','SUCCESS','FAILED','SKIPPED') NOT NULL DEFAULT 'PENDING' COMMENT '处理状态',
    quality_status ENUM('PENDING','VALID','REVIEW','INVALID') NOT NULL DEFAULT 'PENDING' COMMENT '质量校验状态',
    error_message  TEXT COMMENT '异常、冲突或隔离原因',
    create_time    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (record_id),
    UNIQUE KEY uk_kg_record_line (dataset_id, line_number),
    UNIQUE KEY uk_kg_record_external (dataset_id, external_id),
    KEY idx_kg_record_process (dataset_id, process_status, quality_status),
    KEY idx_kg_record_name (record_name),
    CONSTRAINT ck_kg_record_line CHECK (line_number > 0),
    CONSTRAINT fk_kg_record_dataset FOREIGN KEY (dataset_id) REFERENCES medkg_kg_dataset (dataset_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='知识数据集原始记录';

-- 3. 实体类型及图谱展示配置。
CREATE TABLE IF NOT EXISTS medkg_kg_entity_type (
    type_id     BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '实体类型ID',
    type_code   VARCHAR(64) NOT NULL COMMENT '类型编码，例如 DISEASE',
    type_name   VARCHAR(128) NOT NULL COMMENT '类型名称',
    description VARCHAR(500) COMMENT '类型定义和分类规则',
    color       VARCHAR(20) COMMENT '节点颜色',
    icon        VARCHAR(128) COMMENT '节点图标标识',
    sort_order  INT NOT NULL DEFAULT 0 COMMENT '展示顺序',
    status      ENUM('ENABLED','DISABLED') NOT NULL DEFAULT 'ENABLED' COMMENT '启用状态',
    PRIMARY KEY (type_id),
    UNIQUE KEY uk_kg_entity_type_code (type_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='医学实体类型';

-- 4. 不同类型允许同名。归一化由导入程序完成，按二进制排序规则比较归一化结果。
CREATE TABLE IF NOT EXISTS medkg_kg_entity (
    entity_id       BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '内部实体ID',
    entity_code     VARCHAR(64) NOT NULL COMMENT '稳定的实体编码',
    type_id         BIGINT UNSIGNED NOT NULL COMMENT '实体主类型',
    entity_name     VARCHAR(255) NOT NULL COMMENT '实体标准显示名称',
    normalized_name VARCHAR(255) COLLATE utf8mb4_0900_bin NOT NULL COMMENT '归一化名称',
    description     TEXT COMMENT '用于检索展示的摘要，完整属性另存',
    review_status   ENUM('PENDING','APPROVED','REJECTED') NOT NULL DEFAULT 'PENDING' COMMENT '审核状态',
    status          ENUM('ENABLED','DISABLED') NOT NULL DEFAULT 'ENABLED' COMMENT '启用状态',
    create_time     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (entity_id),
    UNIQUE KEY uk_kg_entity_code (entity_code),
    UNIQUE KEY uk_kg_entity_type_name (type_id, normalized_name),
    UNIQUE KEY uk_kg_entity_id_type (entity_id, type_id),
    KEY idx_kg_entity_name (normalized_name),
    KEY idx_kg_entity_display (entity_name),
    CONSTRAINT ck_kg_entity_name CHECK (CHAR_LENGTH(TRIM(entity_name)) > 0 AND CHAR_LENGTH(TRIM(normalized_name)) > 0),
    CONSTRAINT fk_kg_entity_type FOREIGN KEY (type_id) REFERENCES medkg_kg_entity_type (type_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='医学知识实体';

-- 5. 一个别名可能指向多个实体，查询时返回候选列表。
CREATE TABLE IF NOT EXISTS medkg_kg_entity_alias (
    alias_id        BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '别名ID',
    entity_id       BIGINT UNSIGNED NOT NULL COMMENT '所属实体',
    alias_name      VARCHAR(255) NOT NULL COMMENT '原始别名',
    normalized_name VARCHAR(255) COLLATE utf8mb4_0900_bin NOT NULL COMMENT '归一化别名',
    alias_type      VARCHAR(32) NOT NULL COMMENT '别名类型，如简称、俗称、英文名',
    record_id       BIGINT UNSIGNED COMMENT '别名首次登记的来源记录',
    review_status   ENUM('PENDING','APPROVED','REJECTED') NOT NULL DEFAULT 'PENDING' COMMENT '审核状态',
    create_time     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (alias_id),
    UNIQUE KEY uk_kg_alias_entity_name (entity_id, normalized_name),
    KEY idx_kg_alias_search (normalized_name, entity_id),
    CONSTRAINT fk_kg_alias_entity FOREIGN KEY (entity_id) REFERENCES medkg_kg_entity (entity_id),
    CONSTRAINT fk_kg_alias_record FOREIGN KEY (record_id) REFERENCES medkg_kg_record (record_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='医学实体别名';

-- 6. 属性类型定义值的解释和展示方式。
CREATE TABLE IF NOT EXISTS medkg_kg_attribute_type (
    attribute_type_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '属性类型ID',
    attribute_code    VARCHAR(64) NOT NULL COMMENT '属性编码，例如 PREVENTION',
    attribute_name    VARCHAR(128) NOT NULL COMMENT '属性名称',
    data_type         VARCHAR(32) NOT NULL DEFAULT 'TEXT' COMMENT '值的逻辑类型，例如 TEXT、NUMBER、JSON',
    description       VARCHAR(500) COMMENT '含义与单位说明',
    sort_order        INT NOT NULL DEFAULT 0 COMMENT '展示顺序',
    status            ENUM('ENABLED','DISABLED') NOT NULL DEFAULT 'ENABLED' COMMENT '启用状态',
    PRIMARY KEY (attribute_type_id),
    UNIQUE KEY uk_kg_attribute_code (attribute_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='实体属性类型';

-- 7. 同一实体同一属性按来源分别保存，避免同名疾病的不同介绍互相覆盖。
CREATE TABLE IF NOT EXISTS medkg_kg_entity_attribute (
    attribute_id      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '属性记录ID',
    entity_id         BIGINT UNSIGNED NOT NULL COMMENT '所属实体',
    attribute_type_id BIGINT UNSIGNED NOT NULL COMMENT '属性类型',
    attribute_value   LONGTEXT NOT NULL COMMENT '完整属性内容',
    record_id         BIGINT UNSIGNED NOT NULL COMMENT '来源记录',
    source_field      VARCHAR(128) NOT NULL COMMENT '原字段，例如 desc、cause、prevent',
    review_status     ENUM('PENDING','APPROVED','REJECTED') NOT NULL DEFAULT 'PENDING' COMMENT '审核状态',
    create_time       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (attribute_id),
    UNIQUE KEY uk_kg_attribute_source (entity_id, attribute_type_id, record_id, source_field),
    CONSTRAINT fk_kg_attribute_entity FOREIGN KEY (entity_id) REFERENCES medkg_kg_entity (entity_id),
    CONSTRAINT fk_kg_attribute_type FOREIGN KEY (attribute_type_id) REFERENCES medkg_kg_attribute_type (attribute_type_id),
    CONSTRAINT fk_kg_attribute_record FOREIGN KEY (record_id) REFERENCES medkg_kg_record (record_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='带来源的实体属性';

-- 8. 每种关系明确允许的两端类型。
CREATE TABLE IF NOT EXISTS medkg_kg_relation_type (
    relation_type_id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '关系类型ID',
    relation_code    VARCHAR(64) NOT NULL COMMENT '关系编码，例如 HAS_SYMPTOM',
    relation_name    VARCHAR(128) NOT NULL COMMENT '正向显示名称',
    source_type_id   BIGINT UNSIGNED NOT NULL COMMENT '头实体类型',
    target_type_id   BIGINT UNSIGNED NOT NULL COMMENT '尾实体类型',
    reverse_name     VARCHAR(128) COMMENT '反向显示名称',
    is_directed      TINYINT UNSIGNED NOT NULL DEFAULT 1 COMMENT '1有向，0无向',
    description      VARCHAR(500) COMMENT '关系含义与适用范围',
    status           ENUM('ENABLED','DISABLED') NOT NULL DEFAULT 'ENABLED' COMMENT '启用状态',
    PRIMARY KEY (relation_type_id),
    UNIQUE KEY uk_kg_relation_code (relation_code),
    UNIQUE KEY uk_kg_relation_types (relation_type_id, source_type_id, target_type_id),
    CONSTRAINT ck_kg_relation_direction CHECK (is_directed IN (0,1)),
    CONSTRAINT fk_kg_relation_source_type FOREIGN KEY (source_type_id) REFERENCES medkg_kg_entity_type (type_id),
    CONSTRAINT fk_kg_relation_target_type FOREIGN KEY (target_type_id) REFERENCES medkg_kg_entity_type (type_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='医学关系类型';

-- 9. 复合外键同时校验节点实际类型和关系允许类型。无向同类型边由导入程序按实体ID升序写入。
CREATE TABLE IF NOT EXISTS medkg_kg_relation (
    relation_id      BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '关系ID',
    source_entity_id BIGINT UNSIGNED NOT NULL COMMENT '头实体ID',
    relation_type_id BIGINT UNSIGNED NOT NULL COMMENT '关系类型ID',
    target_entity_id BIGINT UNSIGNED NOT NULL COMMENT '尾实体ID',
    source_type_id   BIGINT UNSIGNED NOT NULL COMMENT '头实体类型校验值',
    target_type_id   BIGINT UNSIGNED NOT NULL COMMENT '尾实体类型校验值',
    review_status    ENUM('PENDING','APPROVED','REJECTED') NOT NULL DEFAULT 'PENDING' COMMENT '审核状态',
    status           ENUM('ENABLED','DISABLED') NOT NULL DEFAULT 'ENABLED' COMMENT '启用状态',
    create_time      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (relation_id),
    UNIQUE KEY uk_kg_entity_relation (source_entity_id, relation_type_id, target_entity_id),
    KEY idx_kg_relation_target (target_entity_id, relation_type_id, source_entity_id),
    CONSTRAINT fk_kg_relation_head FOREIGN KEY (source_entity_id, source_type_id) REFERENCES medkg_kg_entity (entity_id, type_id),
    CONSTRAINT fk_kg_relation_tail FOREIGN KEY (target_entity_id, target_type_id) REFERENCES medkg_kg_entity (entity_id, type_id),
    CONSTRAINT fk_kg_relation_schema FOREIGN KEY (relation_type_id, source_type_id, target_type_id)
        REFERENCES medkg_kg_relation_type (relation_type_id, source_type_id, target_type_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='医学实体关系';

-- 10. 多条原始记录可为同一关系提供证据，数组成员可用 symptom[0] 等路径定位。
CREATE TABLE IF NOT EXISTS medkg_kg_evidence (
    evidence_id       BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '证据ID',
    relation_id       BIGINT UNSIGNED NOT NULL COMMENT '所属关系',
    record_id         BIGINT UNSIGNED NOT NULL COMMENT '原始记录',
    source_field      VARCHAR(128) NOT NULL COMMENT '原字段或数组成员路径',
    evidence_text     TEXT COMMENT '原文片段，缺少原句时可留空',
    extraction_method VARCHAR(32) NOT NULL COMMENT '提取方式，如 RULE、IMPORT、ANNOTATION',
    create_time       DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    PRIMARY KEY (evidence_id),
    UNIQUE KEY uk_kg_evidence_source (relation_id, record_id, source_field),
    KEY idx_kg_evidence_record (record_id, relation_id),
    CONSTRAINT fk_kg_evidence_relation FOREIGN KEY (relation_id) REFERENCES medkg_kg_relation (relation_id),
    CONSTRAINT fk_kg_evidence_record FOREIGN KEY (record_id) REFERENCES medkg_kg_record (record_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='医学关系来源与原文证据';

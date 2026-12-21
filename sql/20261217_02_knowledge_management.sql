-- 先执行 20261217_01_create_knowledge_graph.sql。重复执行保留已有配置。
USE med_knowledge_graph;
SET NAMES utf8mb4;
SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
    AND table_name='medkg_kg_dataset' AND column_name='processed_count'), 'SELECT 1',
    'ALTER TABLE medkg_kg_dataset ADD processed_count BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT ''已处理行数'',
     ADD import_error VARCHAR(512) COMMENT ''最近导入异常'', ADD import_token CHAR(32) COMMENT ''运行令牌''');
PREPARE kg_upgrade FROM @ddl;
EXECUTE kg_upgrade;
DEALLOCATE PREPARE kg_upgrade;

-- 人工维护的属性允许无导入记录，使用独立的来源标记。
ALTER TABLE medkg_kg_entity_attribute MODIFY record_id BIGINT UNSIGNED NULL COMMENT '来源记录，人工录入可为空';

START TRANSACTION;
INSERT INTO medkg_kg_entity_type(type_code,type_name,color,sort_order)
SELECT code,title,color,seq FROM (
    SELECT 'DISEASE' code, '疾病' title, '#3575DA' color, 1 seq
    UNION ALL
    SELECT 'SYMPTOM' code, '症状' title, '#169875' color, 2 seq
    UNION ALL
    SELECT 'DEPARTMENT' code, '科室' title, '#D78C24' color, 3 seq
    UNION ALL
    SELECT 'EXAMINATION' code, '检查项目' title, '#8865C8' color, 4 seq
    UNION ALL
    SELECT 'TREATMENT' code, '治疗方式' title, '#CE6242' color, 5 seq
    UNION ALL
    SELECT 'DRUG' code, '药品' title, '#BA456B' color, 6 seq
    UNION ALL
    SELECT 'FOOD' code, '食物' title, '#639C37' color, 7 seq
    UNION ALL
    SELECT 'RECIPE' code, '食谱' title, '#967351' color, 8 seq
    UNION ALL
    SELECT 'MANUFACTURER' code, '生产商' title, '#657789' color, 9 seq
) x WHERE NOT EXISTS (SELECT 1 FROM medkg_kg_entity_type t WHERE t.type_code=x.code);

INSERT INTO medkg_kg_attribute_type(attribute_code,attribute_name,sort_order)
SELECT code,title,seq FROM (
    SELECT 'DESCRIPTION' code, '疾病简介' title, 1 seq
    UNION ALL
    SELECT 'CAUSE' code, '发病原因' title, 2 seq
    UNION ALL
    SELECT 'PREVENTION' code, '预防措施' title, 3 seq
    UNION ALL
    SELECT 'SUSCEPTIBLE_POPULATION' code, '易感人群' title, 4 seq
    UNION ALL
    SELECT 'TRANSMISSION' code, '传播途径' title, 5 seq
    UNION ALL
    SELECT 'PREVALENCE' code, '患病比例' title, 6 seq
    UNION ALL
    SELECT 'TREATMENT_DURATION' code, '治疗周期' title, 7 seq
    UNION ALL
    SELECT 'CURE_RATE' code, '治愈概率' title, 8 seq
    UNION ALL
    SELECT 'TREATMENT_COST' code, '治疗费用' title, 9 seq
    UNION ALL
    SELECT 'INSURANCE_STATUS' code, '医保情况' title, 10 seq
    UNION ALL
    SELECT 'CATEGORY' code, '分类路径' title, 11 seq
) x WHERE NOT EXISTS (SELECT 1 FROM medkg_kg_attribute_type t WHERE t.attribute_code=x.code);

INSERT INTO medkg_kg_relation_type(relation_code,relation_name,source_type_id,target_type_id)
SELECT x.code,x.title,s.type_id,t.type_id FROM (
    SELECT 'HAS_SYMPTOM' code, '相关症状' title, 'DISEASE' head_code, 'SYMPTOM' tail_code, 1 seq
    UNION ALL
    SELECT 'ASSOCIATED_DISEASE' code, '关联疾病' title, 'DISEASE' head_code, 'DISEASE' tail_code, 2 seq
    UNION ALL
    SELECT 'VISIT_DEPARTMENT' code, '就诊科室' title, 'DISEASE' head_code, 'DEPARTMENT' tail_code, 3 seq
    UNION ALL
    SELECT 'PARENT_DEPARTMENT' code, '上级科室' title, 'DEPARTMENT' head_code, 'DEPARTMENT' tail_code, 4 seq
    UNION ALL
    SELECT 'RELATED_EXAMINATION' code, '相关检查' title, 'DISEASE' head_code, 'EXAMINATION' tail_code, 5 seq
    UNION ALL
    SELECT 'RELATED_TREATMENT' code, '相关治疗' title, 'DISEASE' head_code, 'TREATMENT' tail_code, 6 seq
    UNION ALL
    SELECT 'COMMON_DRUG' code, '常用药物' title, 'DISEASE' head_code, 'DRUG' tail_code, 7 seq
    UNION ALL
    SELECT 'RECOMMENDED_DRUG' code, '来源推荐药物' title, 'DISEASE' head_code, 'DRUG' tail_code, 8 seq
    UNION ALL
    SELECT 'SUITABLE_FOOD' code, '来源适宜食物' title, 'DISEASE' head_code, 'FOOD' tail_code, 9 seq
    UNION ALL
    SELECT 'AVOID_FOOD' code, '来源忌食食物' title, 'DISEASE' head_code, 'FOOD' tail_code, 10 seq
    UNION ALL
    SELECT 'RELATED_RECIPE' code, '相关食谱' title, 'DISEASE' head_code, 'RECIPE' tail_code, 11 seq
    UNION ALL
    SELECT 'PRODUCED_BY' code, '生产商' title, 'DRUG' head_code, 'MANUFACTURER' tail_code, 12 seq
) x JOIN medkg_kg_entity_type s ON s.type_code=x.head_code JOIN medkg_kg_entity_type t ON t.type_code=x.tail_code
WHERE NOT EXISTS (SELECT 1 FROM medkg_kg_relation_type r WHERE r.relation_code=x.code);

INSERT INTO sys_menu(menu_name,parent_id,order_num,path,menu_type,icon,create_by,create_time)
SELECT '知识库管理',0,6,'knowledge','M','tree','admin',NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=0 AND path='knowledge');
SET @kg_root=(SELECT menu_id FROM sys_menu WHERE parent_id=0 AND path='knowledge' AND menu_type='M');

INSERT INTO sys_menu(menu_name,parent_id,order_num,path,component,menu_type,is_cache,perms,icon,create_by,create_time)
SELECT title,@kg_root,seq,route,CONCAT('knowledge/',route,'/index'),'C',1,'knowledge:read',icon,'admin',NOW() FROM (
    SELECT 'datasets' route, '数据集管理' title, 'server' icon, 1 seq
    UNION ALL
    SELECT 'records' route, '原始记录管理' title, 'documentation' icon, 2 seq
    UNION ALL
    SELECT 'entities' route, '医学实体管理' title, 'component' icon, 3 seq
    UNION ALL
    SELECT 'relations' route, '实体关系管理' title, 'link' icon, 4 seq
    UNION ALL
    SELECT 'evidence' route, '知识证据管理' title, 'clipboard' icon, 5 seq
    UNION ALL
    SELECT 'entityTypes' route, '实体类型管理' title, 'tree' icon, 6 seq
    UNION ALL
    SELECT 'attributeTypes' route, '属性类型管理' title, 'list' icon, 7 seq
    UNION ALL
    SELECT 'relationTypes' route, '关系类型管理' title, 'tree-table' icon, 8 seq
) x WHERE NOT EXISTS (SELECT 1 FROM sys_menu m WHERE m.parent_id=@kg_root AND m.path=x.route);

INSERT INTO sys_menu(menu_name,parent_id,order_num,path,menu_type,perms,create_by,create_time)
SELECT x.title,m.menu_id,x.seq,'#','F',x.permission,'admin',NOW() FROM (
    SELECT 'datasets' route, '上传与导入' title, 'knowledge:import' permission, 1 seq
    UNION ALL
    SELECT 'records' route, '记录审核' title, 'knowledge:review' permission, 2 seq
    UNION ALL
    SELECT 'entities' route, '知识维护' title, 'knowledge:edit' permission, 3 seq
    UNION ALL
    SELECT 'relations' route, '删除关系' title, 'knowledge:remove' permission, 4 seq
    UNION ALL
    SELECT 'entityTypes' route, '类型维护' title, 'knowledge:types' permission, 5 seq
) x JOIN sys_menu m ON m.parent_id=@kg_root AND m.path=x.route
WHERE NOT EXISTS (SELECT 1 FROM sys_menu f WHERE f.parent_id=m.menu_id AND f.perms=x.permission);

INSERT INTO sys_role_menu(role_id,menu_id)
SELECT r.role_id,m.menu_id FROM sys_role r CROSS JOIN sys_menu m
WHERE r.role_id=1 AND r.role_key='admin' AND (m.menu_id=@kg_root OR m.parent_id=@kg_root
    OR m.parent_id IN (SELECT menu_id FROM sys_menu WHERE parent_id=@kg_root))
AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id=r.role_id AND rm.menu_id=m.menu_id);
COMMIT;

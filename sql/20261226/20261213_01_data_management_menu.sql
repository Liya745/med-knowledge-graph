-- 若依数据管理菜单。先执行采集器结构升级和注册字段脚本。可重复运行，仅给管理员角色补齐授权。
USE med_knowledge_graph;
SET NAMES utf8mb4;
START TRANSACTION;

INSERT INTO sys_menu (menu_name,parent_id,order_num,path,menu_type,icon,create_by,create_time)
SELECT '数据管理',0,5,'collection','M','tree-table','admin',NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=0 AND path='collection');

SET @collection_root = (SELECT menu_id FROM sys_menu WHERE parent_id=0 AND path='collection' AND menu_type='M');

INSERT INTO sys_menu (menu_name,parent_id,order_num,path,component,menu_type,is_cache,perms,icon,create_by,create_time)
SELECT m.label,@collection_root,m.seq,m.route,CONCAT('collection/',m.route,'/index'),'C',1,
       CONCAT('collection:',m.resource,':list'),m.icon,'admin',NOW()
FROM (
    SELECT '采集器管理' label,1 seq,'collectors' route,'collector' resource,'component' icon
    UNION ALL
    SELECT '数据来源管理' label,2 seq,'sources' route,'source' resource,'link' icon
    UNION ALL
    SELECT '采集批次管理' label,3 seq,'batches' route,'batch' resource,'job' icon
    UNION ALL
    SELECT '原数据管理' label,4 seq,'items' route,'item' resource,'documentation' icon
) m
WHERE @collection_root IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM sys_menu s WHERE s.parent_id=@collection_root AND s.path=m.route
);

INSERT INTO sys_menu (menu_name,parent_id,order_num,path,menu_type,perms,create_by,create_time)
SELECT a.label,p.menu_id,a.seq,'#','F',a.permission,'admin',NOW()
FROM (
    SELECT 'collectors' route,1 seq,'查询详情' label,'collection:collector:query' permission
    UNION ALL
    SELECT 'collectors' route,2 seq,'同步采集器' label,'collection:collector:sync' permission
    UNION ALL
    SELECT 'collectors' route,3 seq,'启用与停用' label,'collection:collector:edit' permission
    UNION ALL
    SELECT 'collectors' route,4 seq,'启动采集' label,'collection:collector:start' permission
    UNION ALL
    SELECT 'sources' route,1 seq,'启用与停用' label,'collection:source:edit' permission
    UNION ALL
    SELECT 'batches' route,1 seq,'批次详情' label,'collection:batch:query' permission
    UNION ALL
    SELECT 'items' route,1 seq,'原件详情' label,'collection:item:query' permission
    UNION ALL
    SELECT 'items' route,2 seq,'下载原件' label,'collection:item:download' permission
) a JOIN sys_menu p ON p.parent_id=@collection_root AND p.path=a.route AND p.menu_type='C'
WHERE NOT EXISTS (SELECT 1 FROM sys_menu s WHERE s.parent_id=p.menu_id AND s.perms=a.permission);

INSERT INTO sys_role_menu (role_id,menu_id)
SELECT r.role_id,m.menu_id FROM sys_role r CROSS JOIN sys_menu m
WHERE r.role_id=1 AND r.role_key='admin'
  AND (m.menu_id=@collection_root OR (m.perms LIKE 'collection:%' AND
       (m.parent_id=@collection_root OR m.parent_id IN (SELECT menu_id FROM sys_menu WHERE parent_id=@collection_root))))
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id=r.role_id AND rm.menu_id=m.menu_id);
COMMIT;
SELECT menu_id,menu_name,parent_id,path,component,perms FROM sys_menu
WHERE menu_id=@collection_root OR perms LIKE 'collection:%' ORDER BY parent_id,order_num;

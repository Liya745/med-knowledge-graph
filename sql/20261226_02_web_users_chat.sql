-- 在业务库执行。前置脚本为公众账号表和数据管理菜单。重复执行不覆盖已有数据和权限。
SET NAMES utf8mb4;
CREATE TABLE IF NOT EXISTS medkg_chat_turn (
    user_id BIGINT NOT NULL COMMENT '公众账号',
    conversation_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '同一会话的 UUID',
    turn_no INT NOT NULL COMMENT '从 1 开始，防止多个窗口覆盖同一轮',
    question TEXT NOT NULL COMMENT '用户提问',
    answer TEXT NOT NULL COMMENT '完整回答',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (user_id, conversation_id, turn_no),
    CONSTRAINT fk_chat_portal_user FOREIGN KEY (user_id) REFERENCES medkg_portal_user(user_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='仅保存已登录公众用户的完整问答';

START TRANSACTION;
INSERT INTO sys_menu (menu_name,parent_id,order_num,path,menu_type,icon,create_by,create_time)
SELECT '数据管理',0,5,'collection','M','tree-table','admin',NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=0 AND path='collection');
SET @root_id=(SELECT menu_id FROM sys_menu WHERE parent_id=0 AND path='collection' AND menu_type='M');

INSERT INTO sys_menu (menu_name,parent_id,order_num,path,component,menu_type,is_cache,perms,icon,create_by,create_time)
SELECT 'Web 用户管理',@root_id,5,'users','collection/users/index','C',1,'collection:webUser:list','user','admin',NOW()
WHERE NOT EXISTS (SELECT 1 FROM sys_menu WHERE parent_id=@root_id AND path='users');
SET @users_id=(SELECT menu_id FROM sys_menu WHERE parent_id=@root_id AND path='users' AND menu_type='C');

INSERT INTO sys_menu (menu_name,parent_id,order_num,path,menu_type,perms,create_by,create_time)
SELECT a.label,@users_id,a.seq,'#','F',a.permission,'admin',NOW()
FROM (SELECT '停用或启用' label,1 seq,'collection:webUser:edit' permission
      UNION ALL SELECT '注销用户',2,'collection:webUser:remove') a
WHERE NOT EXISTS (SELECT 1 FROM sys_menu m WHERE m.parent_id=@users_id AND m.perms=a.permission);

INSERT INTO sys_role_menu (role_id,menu_id)
SELECT r.role_id,m.menu_id FROM sys_role r CROSS JOIN sys_menu m
WHERE r.role_id=1 AND r.role_key='admin'
  AND (m.menu_id IN (@root_id,@users_id) OR (m.parent_id=@users_id AND m.perms IN ('collection:webUser:edit','collection:webUser:remove')))
  AND NOT EXISTS (SELECT 1 FROM sys_role_menu rm WHERE rm.role_id=r.role_id AND rm.menu_id=m.menu_id);
COMMIT;

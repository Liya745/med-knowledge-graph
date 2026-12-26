-- 仅创建医知科普公众账号，不读写若依 sys_user 或权限表。
CREATE TABLE IF NOT EXISTS medkg_portal_user (
    user_id BIGINT NOT NULL AUTO_INCREMENT COMMENT '公众用户 ID',
    email VARCHAR(254) NOT NULL COMMENT '验证通过的投递邮箱',
    email_key VARCHAR(254) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '去首尾空白并转小写的登录邮箱',
    password_hash VARCHAR(255) NOT NULL COMMENT 'Argon2id 密码摘要',
    nickname VARCHAR(40) NOT NULL DEFAULT '医知用户' COMMENT '展示昵称',
    email_verified_at DATETIME NOT NULL COMMENT '邮箱验证时间',
    status TINYINT NOT NULL DEFAULT 0 COMMENT '0 正常，1 禁用',
    session_version BIGINT NOT NULL DEFAULT 0 COMMENT '改密、重置或禁用时递增，撤销已有会话',
    last_login_at DATETIME DEFAULT NULL COMMENT '最后登录时间',
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    PRIMARY KEY (user_id),
    UNIQUE KEY uk_portal_email (email_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='医知科普公众账号';

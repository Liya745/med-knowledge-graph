package com.medkg.busi.portal.account;

import com.medkg.common.core.page.TableDataInfo;
import com.medkg.common.exception.ServiceException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import javax.sql.DataSource;
import java.util.ArrayList;

/** 后台仅管理公众账号资料和状态，不提供密码或对话内容。 */
@Service
public class PortalUserAdmin {
    private final JdbcTemplate db;
    private final PortalState state;

    /** 复用业务数据源。 */
    public PortalUserAdmin(DataSource source, PortalState state) {
        this.db = new JdbcTemplate(source);
        this.state = state;
    }

    /** 按昵称、邮箱和状态分页，明确列出可展示字段。 */
    public TableDataInfo list(String keyword, Integer status, int page, int size) {
        String where = " from medkg_portal_user where 1=1";
        var args = new ArrayList<Object>();
        if (!keyword.isBlank()) {
            where += " and (locate(?,nickname)>0 or locate(?,email)>0)";
            args.add(keyword.strip());
            args.add(keyword.strip());
        }
        if (status != null) {
            where += " and status=?";
            args.add(status);
        }
        long total = db.queryForObject("select count(*)" + where, Long.class, args.toArray());
        int limit = Math.clamp(size, 1, 100);
        args.add(limit);
        args.add((Math.max(1, page) - 1L) * limit);
        String fields = "select user_id userId,email,nickname,status,created_at createdAt,last_login_at lastLoginAt";
        var rows = db.queryForList(fields + where + " order by user_id desc limit ? offset ?", args.toArray());
        TableDataInfo result = new TableDataInfo(rows, total);
        result.setCode(200);
        return result;
    }

    /** 切换状态时撤销旧凭证，恢复后也需要重新登录。 */
    public void change(long id, boolean enabled) {
        int status = enabled ? 0 : 1;
        String sql = "update medkg_portal_user set status=?,session_version=session_version+1 where user_id=? and status<>?";
        if (db.update(sql, status, id, status) != 1) throw new ServiceException("用户不存在或状态已变化，请刷新");
    }

    /** 物理删除账号，数据库外键同步清除历史。允许重新获取注册码，保留全站和 IP 防滥用限额。 */
    @Transactional
    public void remove(long id) {
        String sql = "select email_key from medkg_portal_user where user_id=? for update";
        String key = db.queryForList(sql, String.class, id).stream().findFirst().orElseThrow(() -> new ServiceException("用户不存在"));
        state.clearAccountLimits(key);
        db.update("delete from medkg_portal_user where user_id=?", id);
    }
}

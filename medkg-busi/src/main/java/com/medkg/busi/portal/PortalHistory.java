package com.medkg.busi.portal;

import com.medkg.common.exception.ServiceException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import javax.sql.DataSource;
import java.util.List;
import java.util.UUID;

/** 每一行代表完整的一问一答。查询始终绑定当前公众账号。 */
@Service
public class PortalHistory {
    public static final int WINDOW = 12;
    private final JdbcTemplate db;

    /** 复用业务数据源。 */
    public PortalHistory(DataSource source) {
        db = new JdbcTemplate(source);
    }

    /** 列表只读取首问摘要和最近活动时间。 */
    public record Summary(String id, String title, String updatedAt) {}
    /** 历史记录与访客输入均使用固定角色顺序。 */
    public record Turn(String question, String answer) {}

    /** 按最新回答时间倒序列出会话。 */
    public List<Summary> list(long user) {
        String sql = """
                select conversation_id, max(case when turn_no=1 then left(question,48) end), max(created_at) last_at
                from medkg_chat_turn where user_id=? group by conversation_id order by last_at desc,conversation_id
                """;
        return db.query(sql, (rs, i) -> new Summary(rs.getString(1), rs.getString(2), rs.getString(3)), user);
    }

    /** 打开历史时返回所有轮次，模型调用只读取最近的窗口。 */
    public List<Turn> read(long user, UUID id, int after) {
        String sql = "select question,answer from medkg_chat_turn where user_id=? and conversation_id=? and turn_no>? order by turn_no";
        var turns = db.query(sql, (rs, i) -> new Turn(rs.getString(1), rs.getString(2)), user, id.toString(), after);
        if (turns.isEmpty()) throw new ServiceException("会话不存在或已更新，请重新打开", 404);
        return turns;
    }

    /** 拒绝过时的页面继续追加，避免混入其他窗口已经产生的问答。 */
    public List<Turn> context(long user, UUID id, int count) {
        if (id == null && count == 0) return List.of();
        if (id == null || count < 1) throw new ServiceException("会话参数错误", 400);
        int after = Math.max(0, count - WINDOW);
        var turns = read(user, id, after);
        if (turns.size() + after != count) throw new ServiceException("会话已更新，请重新打开", 409);
        return turns;
    }

    /** 回答生成完成后再写入。唯一键阻止并发写入同一轮，账号删除时由外键清理。 */
    public void save(long user, UUID id, int turn, String question, String answer) {
        try {
            db.update("insert into medkg_chat_turn(user_id,conversation_id,turn_no,question,answer) values(?,?,?,?,?)",
                    user, id.toString(), turn, question, answer);
        } catch (DuplicateKeyException ex) {
            throw new ServiceException("会话已更新，请重新打开", 409);
        }
    }
}

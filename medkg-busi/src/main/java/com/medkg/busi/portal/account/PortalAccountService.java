package com.medkg.busi.portal.account;

import com.medkg.common.exception.ServiceException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.util.Locale;
import java.util.regex.Pattern;

/** 公众账号只读写 medkg_portal_user，不创建后台角色或登录对象。 */
@Service
public class PortalAccountService {
    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9_%+.-]+@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:\\.[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)+");
    private final JdbcTemplate db;
    private final PortalState state;
    private final PortalMail mail;
    private final Argon2PasswordEncoder passwords = new Argon2PasswordEncoder(16, 32, 1, 19456, 2);
    private final String dummyHash = passwords.encode("unused timing placeholder");

    /** 复用项目数据源和 Redis，不复用后台账号。 */
    public PortalAccountService(DataSource source, PortalState state, PortalMail mail) {
        this.db = new JdbcTemplate(source);
        this.state = state;
        this.mail = mail;
    }

    /** 仅将这三个字段提供给用户端。 */
    public record Profile(long userId, String email, String nickname) {}

    /** 认证内部数据，禁止用作接口响应。 */
    private record Account(Profile profile, String hash, long version, boolean enabled) {}

    /** 统一登录比较规则，保留原始投递地址中的点号、加号及大小写。 */
    private String normalize(String email) {
        String address = email == null ? "" : email.strip();
        int at = address.indexOf('@');
        if (address.length() > 254 || at < 1 || at > 64 || address.startsWith(".") || address.contains("..")
                || address.contains(".@") || !EMAIL.matcher(address).matches()) {
            throw new ServiceException("请输入有效邮箱", 400);
        }
        return address.toLowerCase(Locale.ROOT);
    }

    /** 查找唯一账号，避免将密码摘要传给前端。 */
    private Account find(String key) {
        String sql = "select user_id,email,nickname,password_hash,session_version,status from medkg_portal_user where email_key=?";
        return db.query(sql, (rs, row) -> new Account(new Profile(rs.getLong(1), rs.getString(2), rs.getString(3)),
                rs.getString(4), rs.getLong(5), rs.getInt(6) == 0), key).stream().findFirst().orElse(null);
    }

    /** 所有邮箱使用同样的发送限额和返回文案。 */
    public void sendCode(String email, String purpose, String ip) {
        String key = normalize(email);
        boolean register = "register".equals(purpose);
        if (!register && !"reset".equals(purpose)) throw new ServiceException("验证码用途无效", 400);
        mail.checkConfigured();
        state.limit("mail-ip", ip, 30, 3600);
        state.limit("cooldown", key, 1, 60);
        state.limit("mail-address", key, 5, 3600);
        state.limit("mail-total", "site", 300, 3600);
        Account account = find(key);
        if (register && account != null || !register && (account == null || !account.enabled())) return;
        String recipient = register ? email.strip() : account.profile().email();
        // 绑定实际投递地址，不能用不同大小写的另一个收件地址完成注册。
        String code = state.issue(purpose, register ? recipient : resetIdentity(account));
        String action = register ? "注册账号" : "重置密码";
        mail.send(recipient, action + "验证码", "您正在" + action + "，验证码为 " + code + "，5 分钟内有效。请勿转发，如非本人操作请忽略。");
    }

    /** 保留用户输入的空格，按 Unicode 字符计数。 */
    private void validatePassword(String password) {
        int size = password == null ? 0 : password.codePointCount(0, password.length());
        if (size < 8 || password.isBlank()) throw new ServiceException("至少8字符", 400);
        if (size > 128) throw new ServiceException("密码最多128字符", 400);
    }

    /** 验证后才写入账号，数据库唯一索引负责并发兜底。 */
    public String register(String email, String code, String password) {
        String key = normalize(email);
        validatePassword(password);
        state.verify("register", email.strip(), code);
        try {
            db.update("insert into medkg_portal_user(email,email_key,password_hash,email_verified_at) values(?,?,?,now())",
                    email.strip(), key, passwords.encode(password));
        } catch (DuplicateKeyException ex) {
            throw new ServiceException("该邮箱已注册，请登录", 409);
        }
        return loginSession(find(key));
    }

    /** 未知邮箱也进行一次密码校验，避免通过耗时区分账号。 */
    public String login(String email, String password, String ip) {
        String key = normalize(email);
        state.limit("login-ip", ip, 60, 600);
        state.limit("login", key, 10, 600);
        Account account = find(key);
        if (password == null || password.length() > 256 || !passwords.matches(password, account == null ? dummyHash : account.hash())
                || account == null || !account.enabled()) {
            throw new ServiceException("邮箱或密码不正确", 400);
        }
        return loginSession(account);
    }

    /** 会话版本与校验密码时读取的版本保持一致。 */
    private String loginSession(Account account) {
        long id = account.profile().userId();
        db.update("update medkg_portal_user set last_login_at=now() where user_id=?", id);
        return state.open(id, account.version());
    }

    /** 每次从数据库校验状态和版本，失效会话不能读取资料。 */
    public Profile profile(String token) {
        PortalState.Session session = state.read(token);
        if (session == null) throw new ServiceException("请重新登录", 401);
        String sql = "select user_id,email,nickname from medkg_portal_user where user_id=? and session_version=? and status=0";
        return db.query(sql, (rs, row) -> new Profile(rs.getLong(1), rs.getString(2), rs.getString(3)), session.id(), session.version())
                .stream().findFirst().orElseThrow(() -> new ServiceException("请重新登录", 401));
    }

    /** 仅开放昵称编辑，限制到当前用户。 */
    public Profile rename(String token, String nickname) {
        Profile user = profile(token);
        String name = nickname == null ? "" : nickname.strip();
        if (name.isBlank() || name.codePointCount(0, name.length()) > 40 || name.chars().anyMatch(Character::isISOControl)) {
            throw new ServiceException("请输入 1 至 40 个字符的昵称", 400);
        }
        db.update("update medkg_portal_user set nickname=? where user_id=? and status=0", name, user.userId());
        return profile(token);
    }

    /** 重置码绑定账号与会话版本，注销后重新注册同一个邮箱也不能沿用旧码。 */
    private String resetIdentity(Account account) {
        return account.profile().userId() + ":" + account.version();
    }

    /** 找回密码只使用已登记的收件地址。 */
    public void reset(String email, String code, String password) {
        String key = normalize(email);
        validatePassword(password);
        state.limit("reset", key, 10, 600);
        Account account = find(key);
        if (account == null || !account.enabled()) throw new ServiceException("验证码错误或已过期", 400);
        state.verify("reset", resetIdentity(account), code);
        replacePassword(account, password);
    }

    /** 本人改密必须再次核对当前密码。 */
    public void changePassword(String token, String current, String password) {
        Profile user = profile(token);
        validatePassword(password);
        state.limit("change", user.email(), 5, 600);
        Account account = find(normalize(user.email()));
        if (current == null || current.length() > 256 || !passwords.matches(current, account.hash())) {
            throw new ServiceException("当前密码错误", 400);
        }
        replacePassword(account, password);
    }

    /** 单条 SQL 同时更新密码和版本，旧会话全部失效。 */
    private void replacePassword(Account account, String password) {
        String sql = "update medkg_portal_user set password_hash=?,session_version=session_version+1 where user_id=? and session_version=? and status=0";
        if (db.update(sql, passwords.encode(password), account.profile().userId(), account.version()) != 1) {
            throw new ServiceException("账号状态已变更，请重试", 409);
        }
        mail.send(account.profile().email(), "密码已更改", "您的密码已更改，所有设备需要重新登录。如非本人操作，请立即找回密码。");
    }
}

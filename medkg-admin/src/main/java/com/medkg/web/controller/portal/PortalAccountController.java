package com.medkg.web.controller.portal;

import com.medkg.busi.portal.account.PortalAccountService;
import com.medkg.busi.portal.account.PortalState;
import com.medkg.common.core.domain.AjaxResult;
import com.medkg.common.exception.ServiceException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** 前台账号接口，客户端永远不能指定所操作的用户 ID。 */
@RestController
@RequestMapping("/portal")
public class PortalAccountController {
    private static final String COOKIE = "MEDKG_PORTAL";
    private static final Logger log = LoggerFactory.getLogger(PortalAccountController.class);
    private final PortalAccountService accounts;
    private final PortalState state;
    private final String origin;

    /** 前端与 API 通过同源代理通信。 */
    public PortalAccountController(PortalAccountService accounts, PortalState state, @Value("${medkg.portal.origin}") String origin) {
        this.accounts = accounts;
        this.state = state;
        this.origin = origin;
    }

    /** 仅接受受信任站点提交的变更，禁止缓存账号资料。 */
    @ModelAttribute
    public void checkOrigin(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        String source = request.getHeader("Origin");
        if ((source != null || !"GET".equals(request.getMethod())) && !origin.equals(source)) {
            throw new ServiceException("请求来源不匹配，请检查站点地址", 403);
        }
    }

    /** 返回一次请求所需的防伪令牌，登录凭证始终留在 HttpOnly Cookie 中。 */
    @GetMapping("/auth/csrf")
    public AjaxResult csrf(CsrfToken token) {
        return AjaxResult.success(Map.of("token", token.getToken()));
    }

    public record CodeRequest(String email, String purpose) {}
    public record Credentials(String email, String password, String code) {}
    public record Nickname(String nickname) {}
    public record Password(String currentPassword, String password) {}

    /** 获取注册或重置验证码，统一响应避免暴露邮箱状态。 */
    @PostMapping("/auth/email-code")
    public AjaxResult code(@RequestBody CodeRequest body, HttpServletRequest request) {
        accounts.sendCode(body.email(), body.purpose(), request.getRemoteAddr());
        return AjaxResult.success();
    }

    /** 邮箱验证成功并注册后直接登录。 */
    @PostMapping("/auth/register")
    public AjaxResult register(@RequestBody Credentials body, @CookieValue(name = COOKIE, required = false) String old,
            HttpServletResponse response) {
        return signedIn(accounts.register(body.email(), body.code(), body.password()), old, response);
    }

    /** 通过邮箱和密码登录。 */
    @PostMapping("/auth/login")
    public AjaxResult login(@RequestBody Credentials body, @CookieValue(name = COOKIE, required = false) String old,
            HttpServletRequest request, HttpServletResponse response) {
        return signedIn(accounts.login(body.email(), body.password(), request.getRemoteAddr()), old, response);
    }

    /** 轮换凭证，撤销同浏览器的旧会话。 */
    private AjaxResult signedIn(String token, String old, HttpServletResponse response) {
        state.close(old);
        cookie(response, token);
        return AjaxResult.success(accounts.profile(token));
    }

    /** 重置完成后需要重新登录。 */
    @PostMapping("/auth/reset-password")
    public AjaxResult reset(@RequestBody Credentials body) {
        accounts.reset(body.email(), body.code(), body.password());
        return AjaxResult.success();
    }

    /** 查询本人资料。 */
    @GetMapping("/me")
    public AjaxResult profile(@CookieValue(name = COOKIE, required = false) String token) {
        return AjaxResult.success(accounts.profile(token));
    }

    /** 修改本人昵称。 */
    @PatchMapping("/me")
    public AjaxResult rename(@RequestBody Nickname body, @CookieValue(name = COOKIE, required = false) String token) {
        return AjaxResult.success(accounts.rename(token, body.nickname()));
    }

    /** 改密并退出。 */
    @PostMapping("/me/password")
    public AjaxResult password(@RequestBody Password body, @CookieValue(name = COOKIE, required = false) String token,
            HttpServletResponse response) {
        accounts.changePassword(token, body.currentPassword(), body.password());
        return logout(token, response);
    }

    /** 退出时同时撤销 Redis 登录态和浏览器凭证。 */
    @PostMapping("/auth/logout")
    public AjaxResult logout(@CookieValue(name = COOKIE, required = false) String token, HttpServletResponse response) {
        state.close(token);
        cookie(response, "");
        return AjaxResult.success();
    }

    /** HTTPS 生产站点启用 Secure，反向代理下也按对外站点地址决定。 */
    private void cookie(HttpServletResponse response, String value) {
        var cookie = ResponseCookie.from(COOKIE, value).path("/").httpOnly(true).secure(origin.startsWith("https://"))
                .sameSite("Lax").maxAge(value.isEmpty() ? 0 : 86400).build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    /** 避免全局异常处理器输出账号请求正文、SQL 或敏感参数。 */
    @ExceptionHandler(Exception.class)
    public AjaxResult failure(Exception error) {
        if (error instanceof ServiceException ex) return AjaxResult.error(ex.getCode(), ex.getMessage());
        log.error("公众账号操作异常 {}", error.getClass().getSimpleName());
        return AjaxResult.error(503, "账号服务暂时不可用，请稍后重试");
    }
}

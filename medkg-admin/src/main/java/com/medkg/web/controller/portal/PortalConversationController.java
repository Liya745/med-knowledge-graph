package com.medkg.web.controller.portal;

import com.medkg.busi.portal.PortalChatService;
import com.medkg.busi.portal.PortalHistory;
import com.medkg.busi.portal.account.PortalAccountService;
import com.medkg.common.annotation.RateLimiter;
import com.medkg.common.core.domain.AjaxResult;
import com.medkg.common.enums.LimitType;
import com.medkg.common.exception.ServiceException;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 访客仅提交当前页上下文，登录用户的会话归属由服务端凭证决定。 */
@RestController
@RequestMapping("/portal/me/chat")
public class PortalConversationController {
    private final PortalAccountService accounts;
    private final PortalHistory history;
    private final PortalChatService chat;
    private final ObjectMapper json;
    private final String origin;

    /** 复用公众账号 Cookie 和 CSRF 防护。 */
    public PortalConversationController(PortalAccountService accounts, PortalHistory history, PortalChatService chat,
            ObjectMapper json, @Value("${medkg.portal.origin}") String origin) {
        this.accounts = accounts;
        this.history = history;
        this.chat = chat;
        this.json = json;
        this.origin = origin;
    }

    /** owner 仅用于检测多窗口切换账号，不能作为授权依据。 */
    public record Request(String question, Long owner, UUID conversationId, int count, List<PortalHistory.Turn> context) {}

    /** 只允许当前登录用户读取自己的数据。 */
    private long owner(String token, long expected) {
        long actual = accounts.profile(token).userId();
        if (expected != actual) throw new ServiceException("账号已切换，请刷新页面", 401);
        return actual;
    }

    /** 获取当前用户的历史会话摘要。 */
    @GetMapping
    public AjaxResult list(@CookieValue(name = "MEDKG_PORTAL", required = false) String token, @RequestParam long owner) {
        return AjaxResult.success(history.list(owner(token, owner)));
    }

    /** 从历史继续提问时，先还原该会话。 */
    @GetMapping("/{id}")
    public AjaxResult read(@CookieValue(name = "MEDKG_PORTAL", required = false) String token, @RequestParam long owner, @PathVariable UUID id) {
        return AjaxResult.success(history.read(owner(token, owner), id, 0));
    }

    /** 每行一条 JSON，避免正文里的换行符和标点被误识别为控制消息。 */
    private void send(HttpServletResponse response, Object event) throws IOException {
        response.getOutputStream().write(json.writeValueAsBytes(event));
        response.getOutputStream().write('\n');
        response.flushBuffer();
    }

    /** 使用 POST 发送问题，实时刷新响应。浏览器断开时关闭模型订阅。 */
    @RateLimiter(time = 60, count = 5, limitType = LimitType.IP)
    @PostMapping("/stream")
    public void stream(@RequestBody Request body, @CookieValue(name = "MEDKG_PORTAL", required = false) String token,
            @RequestHeader(name = "Origin", defaultValue = "") String source, HttpServletResponse response) throws IOException {
        response.setContentType("application/x-ndjson;charset=UTF-8");
        response.setHeader("Cache-Control", "no-store, no-transform");
        response.setHeader("X-Accel-Buffering", "no");
        try {
            if (!origin.equals(source)) throw new ServiceException("请求来源不匹配", 403);
            boolean guest = body.owner() == null;
            UUID id = body.conversationId();
            List<PortalHistory.Turn> context;
            if (guest) {
                if (id != null) throw new ServiceException("请先登录", 401);
                context = body.context() == null ? List.of() : body.context();
            } else {
                context = history.context(owner(token, body.owner()), id, body.count());
                if (id == null) id = UUID.randomUUID();
            }
            StringBuilder answer = new StringBuilder();
            try (var chunks = chat.stream(body.question(), context)) {
                var iterator = chunks.iterator();
                while (iterator.hasNext()) {
                    String text = iterator.next();
                    answer.append(text);
                    send(response, Map.of("delta", text));
                }
            }
            if (answer.toString().isBlank()) throw new ServiceException("AI 未返回有效回答，请重试", 502);
            if (!guest) {
                history.save(owner(token, body.owner()), id, body.count() + 1, body.question().strip(), answer.toString());
            }
            send(response, Map.of("done", true, "conversationId", guest ? "" : id.toString()));
        } catch (ServiceException ex) {
            send(response, Map.of("error", ex.getMessage(), "code", ex.getCode()));
        } catch (RuntimeException ex) {
            send(response, Map.of("error", "生成或保存回答失败，请稍后重试"));
        }
    }
}

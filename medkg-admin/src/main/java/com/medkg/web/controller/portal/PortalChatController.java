package com.medkg.web.controller.portal;

import com.medkg.busi.portal.PortalChatService;
import com.medkg.common.annotation.Anonymous;
import com.medkg.common.annotation.RateLimiter;
import com.medkg.common.core.domain.AjaxResult;
import com.medkg.common.enums.LimitType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import java.util.Map;

/** 用户端 AI 健康问答入口。 */
@RestController
public class PortalChatController {
    private final PortalChatService chat;

    /** 注入问答服务。 */
    public PortalChatController(PortalChatService chat) {
        this.chat = chat;
    }

    /** 浏览器只提交问题，不能指定上游地址、模型或系统提示。 */
    public record Question(String question) {}

    /** 限制匿名请求频率，避免重复消耗模型额度。 */
    @Anonymous
    @RateLimiter(time = 60, count = 5, limitType = LimitType.IP)
    @PostMapping("/portal/chat")
    public AjaxResult ask(@RequestBody Question request) {
        return AjaxResult.success(Map.of("answer", chat.ask(request.question())));
    }
}

package com.medkg.busi.portal;

import com.medkg.common.exception.ServiceException;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.ai.deepseek.api.DeepSeekApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import java.util.List;
import java.util.ArrayList;
import java.time.Duration;
import java.util.stream.Stream;

/** 用户端健康科普问答，系统提示和上下文角色由后端指定。 */
@Service
public class PortalChatService {
    private static final String INSTRUCTIONS = """
            你是医知科普的健康知识助手。用简明中文回答健康问题，说明不确定性，不编造引用。
            按内容需要使用 Markdown 小标题、加粗、列表和表格，段落之间留空行。不要使用 HTML 或把整篇回答包在代码块里。
            不作个体诊断，不开处方或指导自行调整剂量。遇到可能危及生命的情况，优先提醒立即联系当地急救服务。
            不索取身份信息。与健康无关的问题请简短引导回健康科普。
            """;
    private final DeepSeekChatModel model;

    /** 未配置密钥时保留知识检索、图谱等功能。 */
    public PortalChatService(@Value("${spring.ai.deepseek.api-key:}") String key, @Value("${spring.ai.deepseek.base-url}") String url,
            @Value("${spring.ai.deepseek.chat.options.model}") String modelName) {
        if (!StringUtils.hasText(key)) {
            model = null;
            return;
        }
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(45000);
        var client = RestClient.builder().requestFactory(factory);
        var api = DeepSeekApi.builder().baseUrl(url).apiKey(key.trim()).restClientBuilder(client).build();
        var options = DeepSeekChatOptions.builder().model(modelName).disableThinking().maxTokens(1024).build();
        // 付费请求出现超时时不自动重发。
        var retry = new RetryTemplate(RetryPolicy.withMaxRetries(0));
        model = DeepSeekChatModel.builder().deepSeekApi(api).options(options).retryTemplate(retry).build();
    }

    /** 校验模型输入，未配置密钥时不影响其他业务。 */
    private void validate(String question) {
        if (!StringUtils.hasText(question) || question.length() > 1000) {
            throw new ServiceException("请输入 1 至 1000 个字符的问题", 400);
        }
        if (model == null) {
            throw new ServiceException("AI 问答尚未配置，请联系管理员", 503);
        }
    }

    /** 逐块返回模型正文，跳过没有文本的控制帧。 */
    public Stream<String> stream(String question, List<PortalHistory.Turn> history) {
        validate(question);
        if (history.size() > PortalHistory.WINDOW) throw new ServiceException("上下文过长", 400);
        List<Message> messages = new ArrayList<>();
        messages.add(new SystemMessage(INSTRUCTIONS));
        for (var turn : history) {
            if (turn == null || !StringUtils.hasText(turn.question()) || turn.question().length() > 1000
                    || !StringUtils.hasText(turn.answer()) || turn.answer().length() > 8192) {
                throw new ServiceException("上下文格式错误", 400);
            }
            messages.add(new UserMessage(turn.question()));
            messages.add(new AssistantMessage(turn.answer()));
        }
        messages.add(new UserMessage(question.strip()));
        return model.stream(new Prompt(messages)).timeout(Duration.ofSeconds(60))
                .filter(chunk -> chunk.getResult() != null && chunk.getResult().getOutput().getText() != null)
                .map(chunk -> chunk.getResult().getOutput().getText()).filter(text -> !text.isEmpty()).toStream(1);
    }

    /** 兼容原有单轮接口。 */
    public String ask(String question) {
        validate(question);
        var prompt = new Prompt(List.of(new SystemMessage(INSTRUCTIONS), new UserMessage(question.strip())));
        String answer;
        try {
            answer = model.call(prompt).getResult().getOutput().getText();
        } catch (RuntimeException ex) {
            throw new ServiceException("AI 服务暂时不可用，请稍后再试", 502);
        }
        if (!StringUtils.hasText(answer)) {
            throw new ServiceException("AI 未返回有效回答，请重新提问", 502);
        }
        return answer;
    }
}

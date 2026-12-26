package com.medkg.busi.portal.account;

import com.medkg.common.exception.ServiceException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

import java.util.concurrent.*;

/** 账号邮件使用独立的有界队列，避免通过 SMTP 等待时间判断邮箱是否注册。 */
@Component
public class PortalMail {
    private static final Logger log = LoggerFactory.getLogger(PortalMail.class);
    private final JavaMailSenderImpl sender = new JavaMailSenderImpl();
    private final ExecutorService workers = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(16));
    private final String from;

    /** 默认使用隐式 TLS，587 端口可切换为强制 STARTTLS。 */
    public PortalMail(@Value("${medkg.portal.mail.host}") String host, @Value("${medkg.portal.mail.port}") int port,
            @Value("${medkg.portal.mail.username}") String username, @Value("${medkg.portal.mail.password}") String password,
            @Value("${medkg.portal.mail.from}") String from, @Value("${medkg.portal.mail.ssl}") boolean ssl) {
        this.from = from.isBlank() ? username : from;
        sender.setHost(host);
        sender.setPort(port);
        sender.setUsername(username);
        sender.setPassword(password);
        sender.setDefaultEncoding("UTF-8");
        var props = sender.getJavaMailProperties();
        props.setProperty("mail.smtp.auth", "true");
        props.setProperty("mail.smtp.ssl.enable", String.valueOf(ssl));
        props.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        props.setProperty("mail.smtp.starttls.required", String.valueOf(!ssl));
        props.setProperty("mail.smtp.connectiontimeout", "5000");
        props.setProperty("mail.smtp.timeout", "8000");
        props.setProperty("mail.smtp.writetimeout", "8000");
    }

    /** 未配置发件服务时明确拒绝发码，其余业务仍可启动。 */
    public void checkConfigured() {
        if (sender.getHost().isBlank() || sender.getUsername().isBlank() || sender.getPassword().isBlank() || from.isBlank()) {
            throw new ServiceException("邮件服务尚未配置，请联系管理员", 503);
        }
    }

    /** 后台投递，不记录验证码、收件地址和邮件正文。 */
    public void send(String email, String subject, String body) {
        try {
            workers.execute(() -> {
                SimpleMailMessage mail = new SimpleMailMessage();
                mail.setFrom(from);
                mail.setTo(email);
                mail.setSubject("【医知科普】" + subject);
                mail.setText(body);
                try {
                    sender.send(mail);
                } catch (RuntimeException ex) {
                    log.warn("账号邮件投递失败，类型 {}，异常 {}", subject, ex.getClass().getSimpleName());
                }
            });
        } catch (RejectedExecutionException ex) {
            log.warn("账号邮件队列已满，类型 {}", subject);
        }
    }

    /** 应用退出时停止邮件线程。 */
    @PreDestroy
    public void close() {
        workers.shutdownNow();
    }
}

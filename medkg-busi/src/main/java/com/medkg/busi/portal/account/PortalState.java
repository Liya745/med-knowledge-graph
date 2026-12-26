package com.medkg.busi.portal.account;

import com.medkg.common.exception.ServiceException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/** 前台验证码、限流计数和会话与后台登录缓存完全分开。 */
@Component
public class PortalState {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final DefaultRedisScript<Long> LIMIT = new DefaultRedisScript<>("""
            local n = redis.call('incr', KEYS[1])
            if n == 1 then redis.call('expire', KEYS[1], ARGV[1]) end
            return n
            """, Long.class);
    private static final DefaultRedisScript<Long> VERIFY = new DefaultRedisScript<>("""
            local value = redis.call('get', KEYS[1])
            if not value then return 0 end
            if value == ARGV[1] then
                redis.call('del', KEYS[1], KEYS[2])
                return 1
            end
            local n = redis.call('incr', KEYS[2])
            if n == 1 then redis.call('expire', KEYS[2], 300) end
            if n >= 5 then redis.call('del', KEYS[1]) end
            return 0
            """, Long.class);
    private final StringRedisTemplate redis;
    private final SecretKeySpec key;

    /** 未指定密钥时生成进程级随机密钥，重启后未使用的验证码自动失效。 */
    public PortalState(StringRedisTemplate redis, @Value("${medkg.portal.code-secret}") String secret) {
        this.redis = redis;
        byte[] bytes = secret.isBlank() ? RANDOM.generateSeed(32) : secret.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        key = new SecretKeySpec(bytes, "HmacSHA256");
    }

    /** 邮箱和短码不以明文出现在 Redis 中。 */
    private String digest(String text) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** 为每个维度独立限流，计数与设置过期时间一次完成。 */
    public void limit(String scope, String identity, int max, int seconds) {
        String name = "portal:limit:" + scope + ":" + digest(identity);
        if (redis.execute(LIMIT, List.of(name), String.valueOf(seconds)) > max) {
            throw new ServiceException("操作过于频繁，请稍后再试", 429);
        }
    }

    /** 注销后清理邮箱维度的临时限制，不影响其他用户。 */
    public void clearAccountLimits(String key) {
        String suffix = ":" + digest(key);
        redis.delete(List.of("portal:limit:cooldown" + suffix, "portal:limit:mail-address" + suffix,
                "portal:limit:login" + suffix, "portal:limit:reset" + suffix));
    }

    /** 同一用途重发后只有最新验证码有效。 */
    public String issue(String purpose, String emailKey) {
        String name = "portal:code:" + purpose + ":" + digest(emailKey);
        String code = String.format(Locale.ROOT, "%06d", RANDOM.nextInt(1000000));
        redis.opsForValue().set(name, digest(name + code), Duration.ofMinutes(5));
        return code;
    }

    /** 原子比对并核销，注册和重置不能互用。 */
    public void verify(String purpose, String emailKey, String code) {
        String name = "portal:code:" + purpose + ":" + digest(emailKey);
        if (code == null || !code.matches("[0-9]{6}") || redis.execute(VERIFY, List.of(name, name + ":errors"), digest(name + code)) != 1) {
            throw new ServiceException("验证码错误或已过期", 400);
        }
    }

    /** 登录后签发随机凭证，缓存仅使用凭证摘要。 */
    public String open(long userId, long version) {
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(RANDOM.generateSeed(32));
        long deadline = System.currentTimeMillis() + Duration.ofHours(24).toMillis();
        redis.opsForValue().set("portal:session:" + digest(token), userId + ":" + version + ":" + deadline, Duration.ofMinutes(30));
        return token;
    }

    /** 续期不超过绝对时限，不能复活已退出的会话。 */
    public Session read(String token) {
        if (token == null || token.length() != 43) return null;
        String name = "portal:session:" + digest(token);
        String value = redis.opsForValue().get(name);
        if (value == null) return null;
        String[] parts = value.split(":");
        long remaining = Long.parseLong(parts[2]) - System.currentTimeMillis();
        if (remaining <= 0) return null;
        redis.expire(name, Duration.ofMillis(Math.min(remaining, 1800000L)));
        return new Session(Long.parseLong(parts[0]), Long.parseLong(parts[1]));
    }

    /** 删除当前浏览器会话。 */
    public void close(String token) {
        if (token != null) redis.delete("portal:session:" + digest(token));
    }

    /** 服务端认证身份，不使用客户端提供的用户 ID。 */
    public record Session(long id, long version) {}
}

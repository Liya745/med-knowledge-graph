package com.medkg.busi.collection.service;

import com.aliyun.oss.ClientBuilderConfiguration;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.common.auth.DefaultCredentialProvider;
import com.aliyun.oss.common.comm.SignVersion;
import com.aliyun.oss.model.ObjectMetadata;
import com.medkg.common.exception.ServiceException;
import jakarta.annotation.PreDestroy;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.medkg.busi.collection.registry.ManifestScanner;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 以内容摘要作为不可变对象的路径，重复投递可安全重写同一份字节。 */
@Component
public class RawObjectStore {
    private final String bucket;
    private final String region;
    private final String accessId;
    private final String accessSecret;
    private OSS client;
    private final JdbcTemplate db;

    public RawObjectStore(@Value("${medkg.oss.bucket:}") String bucket, @Value("${medkg.oss.region:}") String region,
            @Value("${medkg.oss.access-key-id:}") String accessId, @Value("${medkg.oss.access-key-secret:}") String accessSecret,
            DataSource source) {
        this.db = new JdbcTemplate(source);
        this.bucket = bucket;
        this.region = region;
        this.accessId = accessId;
        this.accessSecret = accessSecret;
    }

    /** 同一对象的上传与末次引用清理互斥，事务提交后才释放当前 MySQL 连接的命名锁。 */
    public void lockObject(String bucket, String key) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("对象锁需要数据库事务");
        }
        String name = HexFormat.of().formatHex(ManifestScanner.digest((bucket + "/" + key).getBytes(StandardCharsets.UTF_8)));
        db.execute((ConnectionCallback<Void>) connection -> {
            try (var query = connection.prepareStatement("SELECT GET_LOCK(?, 30)")) {
                query.setString(1, name);
                try (var result = query.executeQuery()) {
                    if (!result.next() || result.getInt(1) != 1) {
                        throw new ServiceException("等待原件操作超时");
                    }
                }
            }
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    try (var release = connection.prepareStatement("SELECT RELEASE_LOCK(?)")) {
                        release.setString(1, name);
                        release.execute();
                    } catch (java.sql.SQLException ex) {
                        throw new IllegalStateException("释放对象锁失败", ex);
                    }
                }
            });
            return null;
        });
    }

    /** 仅清理本项目按摘要生成的原件路径。 */
    public void delete(String storedBucket, String key) {
        if (!bucket().equals(storedBucket) || !key.matches("raw/sha256/[0-9a-f]{2}/[0-9a-f]{64}")) {
            throw new ServiceException("原件清理路径无效");
        }
        client().deleteObject(storedBucket, key);
    }

    /** 返回当前原件存储空间，并在发起任务前检查必要配置。 */
    public String bucket() {
        if (bucket.isBlank() || region.isBlank() || accessId.isBlank() || accessSecret.isBlank()) {
            throw new ServiceException("请先配置 medkg.oss 的存储空间、地域和访问凭据");
        }
        return bucket;
    }

    private synchronized OSS client() {
        if (client == null) {
            ClientBuilderConfiguration config = new ClientBuilderConfiguration();
            config.setSignatureVersion(SignVersion.V4);
            config.setConnectionTimeout(10000);
            config.setSocketTimeout(60000);
            client = OSSClientBuilder.create().endpoint("https://oss-" + region + ".aliyuncs.com")
                    .region(region).credentialsProvider(new DefaultCredentialProvider(accessId, accessSecret))
                    .clientConfiguration(config).build();
        }
        return client;
    }

    /** 使用 OSS 的 Content-MD5 传输校验，原始网页按文件下载。 */
    public void put(String key, byte[] bytes) {
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentType("application/octet-stream");
        metadata.setContentDisposition("attachment");
        metadata.setContentLength(bytes.length);
        try {
            metadata.setContentMD5(Base64.getEncoder().encodeToString(MessageDigest.getInstance("MD5").digest(bytes)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
        client().putObject(bucket(), key, new ByteArrayInputStream(bytes), metadata);
    }

    /** 仅从当前配置的存储空间读取已登记的原件。 */
    public void download(String storedBucket, String key, OutputStream output) throws IOException {
        if (!bucket().equals(storedBucket) || key == null || key.isBlank()) {
            throw new ServiceException("原件存储位置无效");
        }
        try (var object = client().getObject(storedBucket, key)) {
            object.getObjectContent().transferTo(output);
        }
    }

    /** 释放 SDK 连接池。 */
    @PreDestroy
    public synchronized void close() {
        if (client != null) {
            client.shutdown();
        }
    }
}

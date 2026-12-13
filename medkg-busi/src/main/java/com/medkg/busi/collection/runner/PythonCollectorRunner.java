package com.medkg.busi.collection.runner;

import com.alibaba.fastjson2.JSONObject;
import com.medkg.busi.collection.registry.CollectorManifest;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.json.JsonMapper;

/** 从 Python 标准输出逐个读取 JSON 对象，直接解码大文件字段，避免整行复制。 */
@Component
public class PythonCollectorRunner {
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();
    private static final Set<String> ENVIRONMENT = Set.of("PATH", "SYSTEMROOT", "WINDIR", "TEMP", "TMP",
            "LANG", "LC_ALL", "HOME", "USERPROFILE", "LOCALAPPDATA", "APPDATA", "PATHEXT",
            "HTTPS_PROXY", "HTTP_PROXY", "NO_PROXY", "SSL_CERT_FILE", "SSL_CERT_DIR");
    private final String python;

    public PythonCollectorRunner(
            @Value("${medkg.collection.python:python}")
            String python) {
        this.python = python;
    }

    /** 只执行扫描生成的模块路径，Python 进程无需数据库和 OSS 凭据。 */
    public Process start(CollectorManifest manifest, long batchId) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(python, "-B", "-m", manifest.module());
        builder.directory(manifest.root().toFile());
        builder.environment().keySet().removeIf(key -> !ENVIRONMENT.contains(key.toUpperCase(Locale.ROOT)));
        builder.environment().put("MEDKG_BATCH_ID", Long.toString(batchId));
        builder.environment().put("PYTHONUTF8", "1");
        builder.redirectError(ProcessBuilder.Redirect.INHERIT);
        return builder.start();
    }

    /** 标准输出必须由同一采集器、运行编号和批次产生。 */
    public void read(Process process, String code, long batchId, BatchProgress progress) throws IOException {
        process.getOutputStream().close();
        try (JsonParser parser = JSON.createParser(process.getInputStream())) {
            while (parser.nextToken() != null) {
                if (parser.currentToken() != JsonToken.START_OBJECT) {
                    throw new IOException("采集事件不是 JSON 对象");
                }
                JSONObject event = new JSONObject();
                byte[] content = null;
                String key;
                while ((key = parser.nextName()) != null) {
                    parser.nextToken();
                    if ("content_base64".equals(key)) {
                        content = parser.getBinaryValue();
                    } else {
                        event.put(key, parser.readValueAs(Object.class));
                    }
                }
                if (!code.equals(event.getString("collector_code")) || batchId != event.getLongValue("batch_id")) {
                    throw new IOException("收到其他采集器或批次的事件");
                }
                progress.accept(event, content);
            }
        }
    }
}

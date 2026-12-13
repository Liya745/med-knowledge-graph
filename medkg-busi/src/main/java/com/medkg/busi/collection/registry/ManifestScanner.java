package com.medkg.busi.collection.registry;

import com.medkg.common.exception.ServiceException;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 仅读取部署文件。只有目录遍历成功才向注册服务交付扫描结果。 */
@Component
public class ManifestScanner {
    private static final Pattern CODE = Pattern.compile("[a-z][a-z0-9_]{0,63}");
    private static final String PREFIX = "medkg_collectors.sources.";
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    private final Path root;

    /** 默认兼容在工程根目录或 medkg-admin 中启动。 */
    public ManifestScanner(
            @Value("${medkg.collection.root:collectors}")
            String directory) {
        Path path = Path.of(directory).toAbsolutePath().normalize();
        if ("collectors".equals(directory) && Path.of("").toAbsolutePath().endsWith("medkg-admin")) {
            path = path.getParent().getParent().resolve("collectors");
        }
        root = path;
    }

    /** 有效项按编码索引，错误按模块全名索引。 */
    public record Snapshot(Map<String, CollectorManifest> valid, Map<String, String> errors) {
    }

    /** 收集后统一判定冲突，避免先扫描到的目录抢占同一编码。 */
    public Snapshot scan() {
        Map<String, String> errors = new LinkedHashMap<>();
        Map<String, CollectorManifest> valid = new LinkedHashMap<>();
        List<CollectorManifest> candidates = new ArrayList<>();
        Map<String, Integer> counts = new HashMap<>();
        Map<String, CollectorManifest.Source> sources = new HashMap<>();
        List<String> conflicts = new ArrayList<>();
        Path base = root.resolve("medkg_collectors/sources");
        try {
            if (!base.toRealPath().equals(root.toRealPath().resolve("medkg_collectors/sources"))) {
                throw new ServiceException("采集器目录指向了部署根目录之外");
            }
            try (var paths = Files.list(base)) {
                for (Path path : paths.sorted().toList()) {
                    String folder = path.getFileName().toString();
                    if (folder.startsWith(".") || folder.equals("__pycache__") || Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                        continue;
                    }
                    try {
                        CollectorManifest manifest = read(path);
                        candidates.add(manifest);
                        counts.merge(manifest.collector().code(), 1, Integer::sum);
                        var source = manifest.source();
                        var previous = sources.putIfAbsent(source.code(), source);
                        if (previous != null && !previous.equals(source)) {
                            conflicts.add(source.code());
                        }
                    } catch (IOException | RuntimeException ex) {
                        errors.put(PREFIX + folder, ex instanceof ServiceException ? ex.getMessage() : "描述文件无法读取或 JSON 格式无效");
                    }
                }
            }
        } catch (IOException | java.io.UncheckedIOException ex) {
            throw new ServiceException("采集器目录无法完整读取，请检查 medkg.collection.root 和文件权限");
        }
        for (CollectorManifest manifest : candidates) {
            String code = manifest.collector().code();
            if (counts.get(code) > 1) {
                errors.put(manifest.module(), "采集器编码重复：" + code);
            } else if (conflicts.contains(manifest.source().code())) {
                errors.put(manifest.module(), "同一来源的描述信息不一致");
            } else {
                valid.put(code, manifest);
            }
        }
        return new Snapshot(valid, errors);
    }

    /** 启动时再次确认清单、入口及数据库记录一致，拒绝执行任意命令。 */
    public CollectorManifest verify(String code, String module, String hash) {
        CollectorManifest current = scan().valid().get(code);
        if (current == null || !current.module().equals(module)
                || !HexFormat.of().formatHex(current.hash()).equalsIgnoreCase(hash)) {
            throw new ServiceException("采集器文件或版本已变化，请先同步采集器");
        }
        return current;
    }

    private CollectorManifest read(Path folder) throws IOException {
        String name = code(folder.getFileName().toString());
        Path manifest = folder.resolve("manifest.json");
        Path entry = folder.resolve("__main__.py");
        if (!folder.toRealPath().equals(folder.getParent().toRealPath().resolve(name))
                || !Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS) || Files.size(entry) == 0
                || !Files.isRegularFile(manifest, LinkOption.NOFOLLOW_LINKS) || Files.size(manifest) > 65536) {
            throw new ServiceException("入口或描述文件缺失、路径异常或描述文件超过 64 KiB");
        }
        byte[] bytes = Files.readAllBytes(manifest);
        JsonNode json = JSON.readTree(bytes);
        JsonNode source = json.path("source");
        JsonNode collector = json.path("collector");
        var origin = new CollectorManifest.Source(code(field(source, "code", 64)), field(source, "name", 128),
                address(field(source, "homepageUrl", 2048)), source.path("termsUrl").isMissingNode()
                || source.path("termsUrl").isNull() ? null : address(field(source, "termsUrl", 2048)));
        var definition = new CollectorManifest.Collector(code(field(collector, "code", 64)), field(collector, "name", 128),
                field(collector, "version", 32), field(collector, "description", 1000));
        return new CollectorManifest(origin, definition, PREFIX + name, digest(bytes), root);
    }

    private static String code(String value) {
        if (!CODE.matcher(value).matches()) {
            throw new ServiceException("目录及编码须以小写字母开头，仅含小写字母、数字和下划线");
        }
        return value;
    }

    private static String field(JsonNode node, String key, int max) {
        JsonNode value = node.path(key);
        if (!value.isString() || value.asString().isBlank() || value.asString().length() > max) {
            throw new ServiceException("字段无效：" + key);
        }
        return value.asString();
    }

    private static String address(String text) {
        URI uri = URI.create(text);
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) {
            throw new ServiceException("来源地址必须使用 HTTPS 且不含用户信息");
        }
        return text;
    }

    /** 按原始字节计算 SHA-256，用于版本检查和文件校验。 */
    public static byte[] digest(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}

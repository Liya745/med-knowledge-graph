package com.medkg.busi.collection.service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.medkg.busi.collection.mapper.CollectionMapper;
import com.medkg.busi.collection.registry.ManifestScanner;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 接收采集器交付的单件原始资料。 */
@Service
public class RawItemService {
    private final CollectionMapper mapper;
    private final RawObjectStore storage;

    public RawItemService(CollectionMapper mapper, RawObjectStore storage) {
        this.mapper = mapper;
        this.storage = storage;
    }

    /** 缺失配置时直接拒绝启动，避免整批下载后无法保存。 */
    public void checkStorage() {
        storage.bucket();
    }

    /** 同一批次按请求定位原件，压缩包成员名属于请求身份的一部分。 */
    private byte[] requestHash(String method, String url, String params) {
        return ManifestScanner.digest((method + "\n" + url + "\n" + params).getBytes(StandardCharsets.UTF_8));
    }

    private Map<String, Object> metadata(long batchId, JSONObject event) {
        String url = event.getString("origin_url");
        String method = event.getString("request_method");
        if (url == null || url.isBlank() || !("GET".equals(method) || "POST".equals(method))) {
            throw new IllegalArgumentException("采集器未提供原始请求信息");
        }
        JSONObject params = event.getJSONObject("request_params");
        String json = params == null ? "{}" : JSON.toJSONString(new TreeMap<>(params));
        Map<String, Object> item = new HashMap<>(event);
        item.put("batchId", batchId);
        item.put("paramsJson", json);
        item.put("requestHash", requestHash(method, url, json));
        String parent = event.getString("parent_origin_url");
        if (parent != null) {
            item.put("parentHash", requestHash("GET", parent, "{}"));
        }
        if (event.containsKey("quality_warning")) {
            item.put("warningJson", event.getJSONObject("quality_warning").toJSONString());
        }
        return item;
    }

    /** 重新校验长度和摘要后上传 OSS，上传成功才登记 STORED。 */
    @Transactional
    public void store(long batchId, JSONObject event, byte[] bytes) {
        var item = metadata(batchId, event);
        if (bytes == null || bytes.length == 0 || bytes.length != event.getLongValue("byte_length")) {
            throw new IllegalArgumentException("原件字节数异常");
        }
        byte[] digest = ManifestScanner.digest(bytes);
        String hex = HexFormat.of().formatHex(digest);
        if (!hex.equals(event.getString("content_sha256"))) {
            throw new IllegalArgumentException("原件 SHA-256 校验失败");
        }
        String key = "raw/sha256/" + hex.substring(0, 2) + "/" + hex;
        item.put("fetchedAt", Timestamp.from(OffsetDateTime.parse(event.getString("fetched_at")).toInstant()));
        item.put("digest", digest);
        item.put("bucket", storage.bucket());
        item.put("objectKey", key);
        item.put("status", "STORED");
        storage.lockObject(storage.bucket(), key);
        storage.put(key, bytes);
        mapper.saveItem(item);
    }

    /** 原件获取失败和平台保存失败均保留原始请求，便于追溯。 */
    public void failed(long batchId, JSONObject event, String error) {
        var item = metadata(batchId, event);
        item.put("status", "FAILED");
        item.put("lastError", org.apache.commons.lang3.StringUtils.left(error, 1000));
        mapper.saveItem(item);
    }
}

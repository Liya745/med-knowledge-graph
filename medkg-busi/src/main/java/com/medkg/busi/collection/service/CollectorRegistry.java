package com.medkg.busi.collection.service;

import com.medkg.busi.collection.mapper.CollectionMapper;
import com.medkg.busi.collection.registry.CollectorManifest;
import com.medkg.busi.collection.registry.ManifestScanner;
import com.medkg.common.exception.ServiceException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 将可信目录中的清单同步为来源和采集器，保留管理员的启停选择。 */
@Service
public class CollectorRegistry {
    private final ManifestScanner scanner;
    private final CollectionMapper mapper;
    private final TransactionTemplate transaction;

    public CollectorRegistry(ManifestScanner scanner, CollectionMapper mapper, PlatformTransactionManager manager) {
        this.scanner = scanner;
        this.mapper = mapper;
        transaction = new TransactionTemplate(manager);
    }

    /** 单次完整扫描只提交一次，读取目录失败时保留上次登记。 */
    public synchronized SyncResult sync() {
        var snapshot = scanner.scan();
        return transaction.execute(status -> register(snapshot));
    }

    /** 返回本次扫描统计和逐文件异常，便于定位未登记的新目录。 */
    public record SyncResult(int registered, int refreshed, int missing, Map<String, String> errors) {
    }

    private SyncResult register(ManifestScanner.Snapshot snapshot) {
        var errors = new LinkedHashMap<>(snapshot.errors());
        Map<String, Map<String, Object>> existing = new LinkedHashMap<>();
        for (var row : mapper.lockRegistry()) {
            existing.put((String) row.get("collectorCode"), row);
        }
        int registered = 0;
        int refreshed = 0;
        int missing = 0;
        for (CollectorManifest manifest : snapshot.valid().values()) {
            String code = manifest.collector().code();
            var row = existing.remove(code);
            if (row != null && !manifest.source().code().equals(row.get("sourceCode"))) {
                String message = "编码已关联其他数据来源：" + code;
                errors.put(manifest.module(), message);
                mapper.markFile(id(row), "INVALID", message);
                continue;
            }
            mapper.saveSource(manifest.source());
            mapper.saveCollector(manifest);
            if (row == null) {
                registered++;
            } else {
                refreshed++;
            }
        }
        for (var row : existing.values()) {
            String reason = errors.get((String) row.get("moduleName"));
            if (reason == null) {
                mapper.markFile(id(row), "MISSING", "未发现与登记编码匹配的描述文件");
                missing++;
            } else {
                mapper.markFile(id(row), "INVALID", reason);
            }
        }
        return new SyncResult(registered, refreshed, missing, errors);
    }

    private static long id(Map<String, Object> row) {
        return ((Number) row.get("collectorId")).longValue();
    }

    /** 按名称、编码、来源和启用状态查询采集器。 */
    public List<Map<String, Object>> list(Long sourceId, String keyword, String status) {
        return mapper.collectors(sourceId, keyword, status);
    }

    /** 获取采集器及其来源和文件状态。 */
    public Map<String, Object> detail(long id) {
        return require(id, false);
    }

    /** 启用须校验来源和部署文件。停用后阻止新任务，已运行的任务自然结束。 */
    public void changeStatus(long id, boolean enable) {
        transaction.executeWithoutResult(tx -> {
            var row = require(id, true);
            if (enable) {
                verifyFiles(row);
            }
            mapper.changeStatus(id, enable ? "ENABLED" : "DISABLED");
        });
    }

    /** 启动和状态变更共用行锁，确保校验与批次创建之间的状态一致。 */
    Map<String, Object> require(long id, boolean lock) {
        var row = mapper.collector(id, lock);
        if (row == null) {
            throw new ServiceException("采集器不存在");
        }
        return row;
    }

    /** 对照最新部署清单和数据库中上次扫描的哈希值。 */
    CollectorManifest verifyFiles(Map<String, Object> row) {
        if (!"ENABLED".equals(row.get("sourceStatus")) || !"NORMAL".equals(row.get("fileStatus"))) {
            throw new ServiceException("来源已停用或采集器文件异常");
        }
        return scanner.verify((String) row.get("collectorCode"), (String) row.get("moduleName"), (String) row.get("manifestHash"));
    }
}

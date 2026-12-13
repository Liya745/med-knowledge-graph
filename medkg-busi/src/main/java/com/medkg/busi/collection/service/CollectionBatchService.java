package com.medkg.busi.collection.service;

import com.medkg.busi.collection.mapper.CollectionMapper;
import com.medkg.busi.collection.registry.CollectorManifest;
import com.medkg.busi.collection.runner.BatchProgress;
import com.medkg.busi.collection.runner.PythonCollectorRunner;
import com.medkg.common.exception.ServiceException;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 创建批次并异步运行采集器，进程生命周期由当前服务实例负责。 */
@Service
public class CollectionBatchService {
    private static final Logger LOG = LoggerFactory.getLogger(CollectionBatchService.class);
    private final CollectionMapper mapper;
    private final CollectorRegistry registry;
    private final PythonCollectorRunner runner;
    private final RawItemService items;
    private final TransactionTemplate transaction;
    private final ThreadPoolExecutor workers;
    private final ScheduledExecutorService monitor = Executors.newSingleThreadScheduledExecutor();
    private final Map<Long, Process> running = new ConcurrentHashMap<>();

    public CollectionBatchService(CollectionMapper mapper, CollectorRegistry registry, PythonCollectorRunner runner,
                                  RawItemService items, PlatformTransactionManager manager,
            @Value("${medkg.collection.concurrency:2}")
            int concurrency) {
        this.mapper = mapper;
        this.registry = registry;
        this.runner = runner;
        this.items = items;
        transaction = new TransactionTemplate(manager);
        workers = new ThreadPoolExecutor(0, concurrency, 60, TimeUnit.SECONDS, new SynchronousQueue<>());
        monitor.scheduleWithFixedDelay(this::heartbeat, 30, 30, TimeUnit.SECONDS);
    }

    /** 返回已提交的批次 ID，启动工作线程前确保数据库事务已经提交。 */
    public long start(long collectorId, String user) {
        items.checkStorage();
        Task task = transaction.execute(status -> {
            var row = registry.require(collectorId, true);
            if (!"ENABLED".equals(row.get("collectorStatus"))) {
                throw new ServiceException("请先启用采集器");
            }
            if (mapper.activeCount(collectorId) > 0) {
                throw new ServiceException("该采集器已有执行中的批次");
            }
            var manifest = registry.verifyFiles(row);
            String number = UUID.randomUUID().toString();
            mapper.createBatch(collectorId, number, manifest.collector().version(), user);
            return new Task(mapper.batchId(number), manifest);
        });
        try {
            workers.execute(() -> execute(task));
        } catch (RejectedExecutionException ex) {
            new BatchProgress(mapper, items, task.id()).finish(null, "采集并发数已到上限");
            throw new ServiceException("采集并发数已到上限，请稍后重试");
        }
        return task.id();
    }

    private record Task(long id, CollectorManifest manifest) {
    }

    private void execute(Task task) {
        BatchProgress progress = new BatchProgress(mapper, items, task.id());
        Process process = null;
        Integer exit = null;
        String error = null;
        try {
            process = runner.start(task.manifest(), task.id());
            running.put(task.id(), process);
            if (workers.isShutdown()) {
                throw new InterruptedException();
            }
            runner.read(process, task.manifest().collector().code(), task.id(), progress);
            exit = process.waitFor();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            error = "采集服务关闭";
        } catch (IOException | RuntimeException ex) {
            error = process == null ? "无法启动 Python，请检查解释器和工作目录" : "读取采集结果或登记失败";
            error += " (" + ex.getClass().getSimpleName() + ")";
            LOG.error("批次 {} {}", task.id(), error);
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
            running.remove(task.id());
            try {
                progress.finish(exit, error);
            } catch (RuntimeException ex) {
                LOG.error("批次 {} 收尾失败，将由心跳超时机制恢复", task.id(), ex);
            }
        }
    }

    /** 仅续约本实例的进程，超过五分钟未续约的批次按既有入库记录收尾。 */
    private void heartbeat() {
        try {
            for (var entry : running.entrySet()) {
                if (mapper.heartbeat(entry.getKey()) == 0) {
                    entry.getValue().destroyForcibly();
                }
            }
            mapper.recover();
        } catch (RuntimeException ex) {
            LOG.warn("采集心跳更新失败，请确认注册增量 SQL 已执行：{}", ex.getClass().getSimpleName());
        }
    }

    /** 查询批次历史。 */
    public List<Map<String, Object>> list(Long collectorId, String status) {
        return mapper.batches(collectorId, status);
    }

    /** 运行中按实际入库明细统计进度。 */
    public Map<String, Object> detail(long batchId) {
        var row = mapper.batch(batchId);
        if (row == null) {
            throw new ServiceException("采集批次不存在");
        }
        return row;
    }

    /** 查询原件索引和失败信息，列表不返回文件内容。 */
    public List<Map<String, Object>> items(long batchId, String status) {
        return mapper.items(batchId, status);
    }

    /** 服务退出时停止本实例启动的进程，给工作线程留出登记最终状态的时间。 */
    @PreDestroy
    public void close() throws InterruptedException {
        monitor.shutdownNow();
        workers.shutdown();
        running.values().forEach(Process::destroyForcibly);
        if (!workers.awaitTermination(10, TimeUnit.SECONDS)) {
            workers.shutdownNow();
        }
    }
}

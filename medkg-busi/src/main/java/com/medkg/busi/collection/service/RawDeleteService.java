package com.medkg.busi.collection.service;

import com.alibaba.fastjson2.JSON;
import com.medkg.busi.collection.mapper.CollectionMapper;
import com.medkg.common.exception.ServiceException;
import jakarta.annotation.PreDestroy;
import java.util.*;
import java.util.concurrent.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import javax.sql.DataSource;

/** 删除任务由服务端快照驱动。数据库事务提交后再逐个清理对象。 */
@Service
public class RawDeleteService {
    private static final Logger LOG = LoggerFactory.getLogger(RawDeleteService.class);
    private static final Set<String> FILTERS = Set.of("keyword", "source", "batchNo", "format", "status", "parentId");
    private static final String TARGETS = "JSON_TABLE(?, '$[*]' COLUMNS (id BIGINT PATH '$')) AS targets";
    private static final String TASK = """
        SELECT task_id taskId,task_status taskStatus,selected_count selectedCount,related_count relatedCount,
               delete_count deleteCount,cascade_delete cascadeDelete,oss_delete_count ossDeleteCount,
               oss_retain_count ossRetainCount,error_message errorMessage,created_at createdAt,
               (SELECT COUNT(*) FROM medkg_oss_cleanup_task q WHERE q.task_id=t.task_id AND cleanup_status='DELETED') deletedFiles,
               (SELECT COUNT(*) FROM medkg_oss_cleanup_task q WHERE q.task_id=t.task_id AND cleanup_status='RETAINED') retainedFiles,
               (SELECT COUNT(*) FROM medkg_oss_cleanup_task q WHERE q.task_id=t.task_id AND cleanup_status='FAILED') failedFiles
        FROM medkg_raw_delete_task t WHERE user_id=?
        """;
    private final JdbcTemplate db;
    private final CollectionMapper mapper;
    private final TransactionTemplate tx;
    private final RawObjectStore storage;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();

    public RawDeleteService(DataSource source, CollectionMapper mapper, PlatformTransactionManager manager, RawObjectStore storage) {
        this.db = new JdbcTemplate(source);
        this.mapper = mapper;
        this.tx = new TransactionTemplate(manager);
        this.storage = storage;
        worker.scheduleWithFixedDelay(this::poll, 5, 3, TimeUnit.SECONDS);
    }

    /** IDS 表示显式勾选，FILTER 表示查询结果全集，可排除取消勾选的记录。 */
    public record Selection(String selectionMode, List<Long> itemIds, Map<String, String> filters,
                            List<Long> excludedIds, Boolean cascade) {
    }

    /** 创建 15 分钟有效的个人预览，确认时只接受任务编号。 */
    public Map<String, Object> preview(long user, Selection selection) {
        return tx.execute(status -> {
            Set<Long> chosen = select(selection);
            String initial = JSON.toJSONString(chosen);
            List<Long> descendants = db.queryForList("""
                WITH RECURSIVE tree AS (
                    SELECT id FROM %s
                    UNION DISTINCT
                    SELECT i.item_id FROM medkg_raw_item i JOIN tree ON i.parent_item_id=tree.id
                ) SELECT id FROM tree
                """.formatted(TARGETS), Long.class, initial);
            int selected = chosen.size();
            boolean cascade = !Boolean.FALSE.equals(selection.cascade());
            if (cascade) {
                chosen.addAll(descendants);
            }
            String ids = JSON.toJSONString(chosen);
            validate(ids, chosen.size(), false);
            var counts = db.queryForMap("""
                WITH picked AS (SELECT id FROM %s),
                objects AS (SELECT DISTINCT i.oss_bucket bucket,i.oss_object_key object_key
                    FROM medkg_raw_item i JOIN picked ON picked.id=i.item_id WHERE i.oss_object_key IS NOT NULL)
                SELECT COUNT(*) total,COALESCE(SUM(EXISTS(
                    SELECT 1 FROM medkg_raw_item r LEFT JOIN picked p ON p.id=r.item_id
                    WHERE r.oss_bucket=o.bucket AND r.oss_object_key=o.object_key AND p.id IS NULL)),0) kept
                FROM objects o
                """.formatted(TARGETS), ids);
            String task = UUID.randomUUID().toString().replace("-", "");
            int kept = ((Number) counts.get("kept")).intValue();
            int total = ((Number) counts.get("total")).intValue();
            db.update("""
                INSERT INTO medkg_raw_delete_task(task_id,user_id,item_ids,selected_count,related_count,
                    cascade_delete,delete_count,oss_delete_count,oss_retain_count) VALUES (?,?,?,?,?,?,?,?,?)
                """, task, user, ids, selected, descendants.size() - selected, cascade, chosen.size(), total - kept, kept);
            return detail(user, task);
        });
    }

    private Set<Long> select(Selection input) {
        Set<Long> ids = new HashSet<>();
        if ("IDS".equals(input.selectionMode()) && input.itemIds() != null) {
            ids.addAll(input.itemIds());
        } else if ("FILTER".equals(input.selectionMode()) && input.filters() != null
                && FILTERS.equals(input.filters().keySet())) {
            ids.addAll(mapper.selectedIds(input.filters()));
            if (input.excludedIds() != null) {
                ids.removeAll(input.excludedIds());
            }
        } else {
            throw new ServiceException("请选择记录或提供完整查询条件");
        }
        if (ids.isEmpty() || ids.stream().anyMatch(id -> id == null || id < 1)) {
            throw new ServiceException("请选择有效的原数据");
        }
        return ids;
    }

    /** 已完成批次才能删除。执行阶段锁定目标和批次，过期快照整体拒绝。 */
    private void validate(String ids, int expected, boolean lock) {
        String query = "SELECT b.batch_status FROM " + TARGETS
                + " JOIN medkg_raw_item i ON i.item_id=targets.id JOIN medkg_raw_batch b ON b.batch_id=i.batch_id";
        List<String> states = db.queryForList(query + (lock ? " FOR UPDATE OF i,b" : ""), String.class, ids);
        if (states.size() != expected) {
            throw new ServiceException("原数据已变化，请刷新后重新预览");
        }
        if (states.contains("PENDING") || states.contains("RUNNING")) {
            throw new ServiceException("选择中包含等待或采集中的批次，请在采集结束后操作");
        }
    }

    /** 幂等确认，重复提交返回同一任务。 */
    public Map<String, Object> submit(long user, String task) {
        db.update("""
            UPDATE medkg_raw_delete_task SET task_status='QUEUED' WHERE user_id=? AND task_id=?
            AND task_status='PREVIEW' AND created_at >= NOW() - INTERVAL 15 MINUTE
            """, user, task);
        var result = detail(user, task);
        if ("PREVIEW".equals(result.get("taskStatus"))) {
            throw new ServiceException("预览已过期，请重新预览");
        }
        return result;
    }

    /** 任务只允许发起人查询。 */
    public Map<String, Object> detail(long user, String task) {
        var result = db.queryForList(TASK + " AND task_id=?", user, task);
        if (result.isEmpty()) {
            throw new ServiceException("删除任务不存在或预览已过期");
        }
        return result.getFirst();
    }

    /** 页面刷新后仍可查看近期任务。 */
    public List<Map<String, Object>> history(long user) {
        return db.queryForList(TASK + " AND task_status!='PREVIEW' ORDER BY created_at DESC LIMIT 20", user);
    }

    /** 只重新排队失败的 OSS 文件，绝不重放已提交的数据库删除。 */
    public void retry(long user, String task) {
        tx.executeWithoutResult(status -> {
            int changed = db.update("""
                UPDATE medkg_raw_delete_task SET task_status='CLEANING',error_message=NULL
                WHERE user_id=? AND task_id=? AND task_status='FAILED' AND item_ids IS NULL
                """, user, task);
            if (changed != 1) {
                throw new ServiceException("当前任务没有可重试的文件");
            }
            db.update("UPDATE medkg_oss_cleanup_task SET cleanup_status='PENDING' WHERE task_id=? AND cleanup_status='FAILED'", task);
        });
    }

    /** 单次事务内锁定快照、登记待清理对象、解除自引用并删除原件。 */
    private void remove(String task) {
        var row = db.queryForMap("SELECT item_ids,delete_count FROM medkg_raw_delete_task WHERE task_id=? FOR UPDATE", task);
        String ids = row.get("item_ids").toString();
        int count = ((Number) row.get("delete_count")).intValue();
        validate(ids, count, true);
        db.update("""
            INSERT INTO medkg_oss_cleanup_task(task_id,bucket_name,object_key)
            SELECT DISTINCT ?,i.oss_bucket,i.oss_object_key FROM medkg_raw_item i
            JOIN %s ON targets.id=i.item_id WHERE i.oss_object_key IS NOT NULL
            """.formatted(TARGETS), task, ids);
        db.update("""
            UPDATE medkg_raw_item child JOIN %s ON targets.id=child.parent_item_id
            JOIN medkg_raw_item parent ON parent.item_id=targets.id
            SET child.parent_origin_url=COALESCE(child.parent_origin_url,parent.origin_url),child.parent_item_id=NULL
            """.formatted(TARGETS), ids);
        int deleted = db.update("DELETE i FROM medkg_raw_item i JOIN " + TARGETS + " ON targets.id=i.item_id", ids);
        if (deleted != count) {
            throw new ServiceException("删除范围发生变化，请重新预览");
        }
        db.update("UPDATE medkg_raw_delete_task SET task_status='CLEANING',item_ids=NULL WHERE task_id=?", task);
    }

    /** 进程重启后继续处理已确认的任务。任务行锁避免多个实例重复执行。 */
    private void poll() {
        try {
            db.update("DELETE FROM medkg_raw_delete_task WHERE task_status='PREVIEW' AND created_at < NOW()-INTERVAL 15 MINUTE LIMIT 50");
            for (int i = 0; i < 30 && !worker.isShutdown(); i++) {
                if (!Boolean.TRUE.equals(tx.execute(this::processNext))) {
                    break;
                }
            }
        } catch (RuntimeException ex) {
            LOG.warn("删除任务执行失败，将在下一轮检查：{}", ex.getClass().getSimpleName());
        }
    }

    private boolean processNext(TransactionStatus transaction) {
        var tasks = db.queryForList("""
            SELECT task_id,task_status FROM medkg_raw_delete_task WHERE task_status IN ('QUEUED','CLEANING')
            ORDER BY created_at LIMIT 1 FOR UPDATE SKIP LOCKED
            """);
        if (tasks.isEmpty()) {
            return false;
        }
        String task = tasks.getFirst().get("task_id").toString();
        if ("QUEUED".equals(tasks.getFirst().get("task_status"))) {
            Object checkpoint = transaction.createSavepoint();
            try {
                remove(task);
            } catch (RuntimeException ex) {
                transaction.rollbackToSavepoint(checkpoint);
                String reason = ex instanceof ServiceException ? ex.getMessage() : "数据库删除失败，请重新预览";
                db.update("UPDATE medkg_raw_delete_task SET task_status='FAILED',error_message=? WHERE task_id=?", reason, task);
                LOG.warn("原件删除任务 {} 已回滚：{}", task, ex.getClass().getSimpleName());
            }
        } else {
            cleanNext(task);
        }
        return true;
    }

    private void cleanNext(String task) {
        var rows = db.queryForList("""
            SELECT id,bucket_name,object_key FROM medkg_oss_cleanup_task
            WHERE task_id=? AND cleanup_status='PENDING' ORDER BY id LIMIT 1 FOR UPDATE
            """, task);
        if (rows.isEmpty()) {
            int failures = db.queryForObject("""
                SELECT COUNT(*) FROM medkg_oss_cleanup_task WHERE task_id=? AND cleanup_status='FAILED'
                """, Integer.class, task);
            db.update("UPDATE medkg_raw_delete_task SET task_status=?,error_message=? WHERE task_id=?",
                    failures == 0 ? "DONE" : "FAILED", failures == 0 ? null : "部分 OSS 文件清理失败", task);
            return;
        }
        var row = rows.getFirst();
        String bucket = row.get("bucket_name").toString();
        String key = row.get("object_key").toString();
        String state;
        String failure = null;
        try {
            storage.lockObject(bucket, key);
            int refs = db.queryForObject("""
                SELECT COUNT(*) FROM medkg_raw_item WHERE oss_bucket=? AND oss_object_key=? FOR UPDATE
                """, Integer.class, bucket, key);
            if (refs == 0) {
                storage.delete(bucket, key);
                state = "DELETED";
            } else {
                state = "RETAINED";
            }
        } catch (RuntimeException ex) {
            state = "FAILED";
            failure = ex.getClass().getSimpleName();
        }
        db.update("UPDATE medkg_oss_cleanup_task SET cleanup_status=?,attempts=attempts+1,last_error=? WHERE id=?",
                state, failure, row.get("id"));
    }

    /** 关闭任务轮询，未提交事务由数据库回滚。 */
    @PreDestroy
    public void close() {
        worker.shutdownNow();
    }
}

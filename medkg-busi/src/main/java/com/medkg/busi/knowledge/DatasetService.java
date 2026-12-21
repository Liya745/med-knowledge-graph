package com.medkg.busi.knowledge;

import com.medkg.busi.collection.registry.ManifestScanner;
import com.medkg.busi.collection.service.RawObjectStore;
import com.medkg.common.exception.ServiceException;
import jakarta.annotation.PreDestroy;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 管理不可变文件快照和异步导入。 */
@Service
public class DatasetService {
    private static final Logger LOG = LoggerFactory.getLogger(DatasetService.class);
    private static final int MAX_BYTES = 64 * 1024 * 1024;
    private static final String SOURCE = "https://github.com/liuhuanyong/QASystemOnMedicalKG";
    private final JdbcTemplate db;
    private final RawObjectStore storage;
    private final TransactionTemplate tx;
    private final ExecutorService worker = new ThreadPoolExecutor(0, 1, 60, TimeUnit.SECONDS, new SynchronousQueue<>());

    public DatasetService(DataSource source, RawObjectStore storage, PlatformTransactionManager manager) {
        db = new JdbcTemplate(source);
        this.storage = storage;
        tx = new TransactionTemplate(manager);
    }

    /** 内容摘要作为版本，重复上传同一文件复用已登记的版本。 */
    public long upload(InputStream input, String parser) throws IOException {
        if (!"MEDICAL_JSON".equals(parser)) {
            throw new ServiceException("请选择 medical.json 解析器");
        }
        byte[] data = input.readNBytes(MAX_BYTES + 1);
        if (data.length == 0 || data.length > MAX_BYTES) {
            throw new ServiceException("请上传大小在 64 MiB 以内的非空文件");
        }
        String content = decode(data);
        if (MedicalParser.names(content).isEmpty()) {
            throw new ServiceException("未识别到含 name 字段的疾病记录");
        }
        byte[] digest = ManifestScanner.digest(data);
        String version = HexFormat.of().formatHex(digest);
        String key = "knowledge/medical/" + version + ".jsonl";
        storage.put(key, data);
        db.update("""
                INSERT INTO medkg_kg_dataset(dataset_code,dataset_name,dataset_version,source_url,file_name,
                    file_format,oss_bucket,oss_object_key,content_sha256,record_count)
                VALUES ('QA_MEDICAL_KG','中文疾病百科',?,?,'medical.json','JSONL',?,?,?,?)
                ON DUPLICATE KEY UPDATE oss_bucket=VALUES(oss_bucket),oss_object_key=VALUES(oss_object_key)
                """, version, SOURCE, storage.bucket(), key, digest, content.lines().count());
        return db.queryForObject("""
                SELECT dataset_id FROM medkg_kg_dataset WHERE dataset_code='QA_MEDICAL_KG'
                AND dataset_version=? AND file_name='medical.json'
                """, Long.class, version);
    }

    private String decode(byte[] data) throws IOException {
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    /** 以令牌独占一个版本。超时任务可由管理员重新发起，旧线程无法继续写入。 */
    public synchronized void start(long dataset) {
        if (worker instanceof ThreadPoolExecutor pool && pool.getActiveCount() > 0) {
            throw new ServiceException("已有导入任务运行，请稍后重试");
        }
        String token = UUID.randomUUID().toString().replace("-", "");
        int changed = db.update("""
                UPDATE medkg_kg_dataset SET import_token=?,import_status='RUNNING',processed_count=0,import_error=NULL
                WHERE dataset_id=? AND dataset_code='QA_MEDICAL_KG'
                AND (import_status<>'RUNNING' OR update_time < NOW() - INTERVAL 30 MINUTE)
                """, token, dataset);
        if (changed != 1) {
            throw new ServiceException("数据集不存在、解析器不匹配或正在导入");
        }
        try {
            worker.execute(() -> execute(dataset, token));
        } catch (RejectedExecutionException ex) {
            fail(dataset, token, "已有导入任务运行，请稍后重试");
            throw new ServiceException("已有导入任务运行，请稍后重试");
        }
    }

    private void execute(long dataset, String token) {
        try {
            var row = db.queryForMap("SELECT * FROM medkg_kg_dataset WHERE dataset_id=?", dataset);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            storage.download((String) row.get("oss_bucket"), (String) row.get("oss_object_key"), output);
            byte[] data = output.toByteArray();
            if (!Arrays.equals(ManifestScanner.digest(data), (byte[]) row.get("content_sha256"))) {
                throw new ServiceException("原件校验失败，请重新上传");
            }
            String content = decode(data);
            Map<String, Integer> names = MedicalParser.names(content);
            KnowledgeWriter writer = new KnowledgeWriter(db, names.keySet());
            List<MedicalParser.Row> rows = new ArrayList<>();
            Set<String> ids = new HashSet<>();
            int number = 0;
            var lines = content.lines().iterator();
            while (lines.hasNext()) {
                rows.add(MedicalParser.parse(++number, lines.next(), names, ids));
                if (rows.size() == 200 || !lines.hasNext()) {
                    tx.executeWithoutResult(status -> {
                        if (db.update("UPDATE medkg_kg_dataset SET processed_count=? WHERE dataset_id=? AND import_token=?",
                                rows.getLast().line(), dataset, token) != 1 || Thread.currentThread().isInterrupted()) {
                            throw new ServiceException("导入已中断");
                        }
                        writer.write(dataset, rows);
                    });
                    rows.clear();
                }
            }
            db.update("""
                    UPDATE medkg_kg_dataset SET import_token=NULL,import_status=IF(EXISTS(
                        SELECT 1 FROM medkg_kg_record WHERE dataset_id=? AND process_status IN ('FAILED','SKIPPED')
                    ),'PARTIAL','SUCCESS') WHERE dataset_id=? AND import_token=?
                    """, dataset, dataset, token);
        } catch (Exception ex) {
            LOG.error("数据集 {} 导入失败，异常类型 {}", dataset, ex.getClass().getName());
            fail(dataset, token, ex instanceof ServiceException ? ex.getMessage() : "导入失败：" + ex.getClass().getSimpleName());
        }
    }

    private void fail(long dataset, String token, String message) {
        db.update("UPDATE medkg_kg_dataset SET import_status='FAILED',import_token=NULL,import_error=? WHERE dataset_id=? AND import_token=?",
                message, dataset, token);
    }

    /** 按已保存的原文重算单行，复用已存在的知识与审核结论。 */
    public void retry(long id) {
        tx.executeWithoutResult(status -> {
            var row = db.queryForMap("""
                    SELECT r.*,d.import_status FROM medkg_kg_record r JOIN medkg_kg_dataset d USING(dataset_id)
                    WHERE record_id=? AND dataset_code='QA_MEDICAL_KG' FOR UPDATE
                    """, id);
            if ("RUNNING".equals(row.get("import_status")) || "SKIPPED".equals(row.get("process_status"))) {
                throw new ServiceException("请等待导入完成，异常原文请修正后上传新版本");
            }
            long dataset = ((Number) row.get("dataset_id")).longValue();
            var names = new HashSet<>(db.queryForList("SELECT record_name FROM medkg_kg_record WHERE dataset_id=?", String.class, dataset));
            var original = new MedicalParser.Row(((Number) row.get("line_number")).intValue(), (String) row.get("external_id"),
                    (String) row.get("record_name"), row.get("raw_content").toString(), (byte[]) row.get("content_sha256"),
                    "VALID", null);
            new KnowledgeWriter(db, names).write(dataset, List.of(original));
            db.update("UPDATE medkg_kg_record SET process_status='SUCCESS' WHERE record_id=?", id);
        });
    }

    /** 应用关闭时中断导入，已提交批次保留。 */
    @PreDestroy
    public void close() {
        worker.shutdownNow();
    }
}

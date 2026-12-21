package com.medkg.busi.knowledge;

import com.medkg.common.exception.ServiceException;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 后台分页查询，表名和排序均来自固定查询定义。 */
@Service
public class KnowledgeQuery {
    private final JdbcTemplate db;
    private static final String EDGES = """
            FROM medkg_kg_relation r JOIN medkg_kg_entity h ON h.entity_id=r.source_entity_id
            JOIN medkg_kg_entity t ON t.entity_id=r.target_entity_id
            JOIN medkg_kg_relation_type k ON k.relation_type_id=r.relation_type_id
            """;
    private static final String EDGE_FIELDS = "r.*,h.entity_name head_name,t.entity_name tail_name,k.relation_name";
    private static final String RECORDS = " FROM medkg_kg_record a JOIN medkg_kg_dataset d USING(dataset_id) ";
    private static final String EVIDENCE = EDGES + """
            JOIN medkg_kg_evidence v ON v.relation_id=r.relation_id
            JOIN medkg_kg_record a ON a.record_id=v.record_id JOIN medkg_kg_dataset d ON d.dataset_id=a.dataset_id
            """;

    public KnowledgeQuery(DataSource source) {
        db = new JdbcTemplate(source);
    }

    /** 返回列表和总数，筛选条件共用同一组绑定参数。 */
    public Map<String, Object> list(String section, Map<String, String> filters) {
        String fields;
        String from;
        String order;
        Query q = new Query(filters);
        switch (section) {
            case "datasets" -> {
                fields = """
                        d.dataset_id,d.dataset_name,d.dataset_version,d.file_name,d.record_count,d.import_status,
                        d.processed_count,d.create_time,d.update_time,d.import_error,d.source_url,d.oss_object_key,
                        IF(d.import_status='RUNNING' AND d.update_time >= NOW() - INTERVAL 30 MINUTE,1,0) active_import,
                        (SELECT COUNT(*) FROM medkg_kg_record a WHERE a.dataset_id=d.dataset_id AND process_status='SKIPPED') skipped_count,
                        (SELECT COUNT(*) FROM medkg_kg_record a WHERE a.dataset_id=d.dataset_id AND quality_status='INVALID') invalid_count,
                        (SELECT COUNT(*) FROM medkg_kg_record a WHERE a.dataset_id=d.dataset_id AND quality_status='REVIEW') review_count
                        """;
                from = "FROM medkg_kg_dataset d";
                order = "d.dataset_id DESC";
                q.like("d.dataset_name","d.file_name");
                q.equal("status","d.import_status");
            }
            case "records" -> {
                fields = "a.record_id,a.line_number,a.record_name,a.process_status,a.quality_status,a.error_message,d.dataset_name,d.dataset_id";
                from = RECORDS;
                order = "a.record_id";
                q.like("a.record_name","a.external_id");
                q.equal("datasetId","a.dataset_id");
                q.equal("status","a.quality_status");
            }
            case "entities" -> {
                fields = """
                        e.*,k.type_name,k.color,
                        (SELECT COUNT(*) FROM medkg_kg_relation r WHERE r.source_entity_id=e.entity_id)
                        + (SELECT COUNT(*) FROM medkg_kg_relation r WHERE r.target_entity_id=e.entity_id) degree
                        """;
                from = "FROM medkg_kg_entity e JOIN medkg_kg_entity_type k USING(type_id)";
                order = "e.entity_id DESC";
                q.names();
                q.equal("typeId","e.type_id");
                q.equal("status","e.review_status");
            }
            case "relations", "evidence" -> {
                boolean evidence = section.equals("evidence");
                fields = evidence ? EDGE_FIELDS + ",v.evidence_id,v.record_id,v.source_field,v.evidence_text,v.extraction_method,"
                        + "a.line_number,d.dataset_name,d.dataset_id" : EDGE_FIELDS;
                from = evidence ? EVIDENCE : EDGES;
                order = evidence ? "v.evidence_id DESC" : "r.relation_id DESC";
                q.like("h.entity_name","t.entity_name");
                q.equal("relationId","r.relation_id");
                q.equal("typeId","r.relation_type_id");
                q.equal("status","r.review_status");
                if (evidence) {
                    q.equal("recordId","v.record_id");
                }
                if (filters.containsKey("entityId") && !filters.get("entityId").isBlank()) {
                    q.where += " AND (r.source_entity_id=? OR r.target_entity_id=?)";
                    q.args.add(filters.get("entityId"));
                    q.args.add(filters.get("entityId"));
                }
            }
            case "entityTypes", "attributeTypes", "relationTypes" -> {
                String prefix = prefix(section);
                fields = "a.*";
                from = "FROM medkg_kg_" + table(section) + " a";
                order = "a." + (section.equals("entityTypes") ? "type_id" : table(section) + "_id");
                q.like("a." + prefix + "_name","a." + prefix + "_code");
                q.equal("status","a.status");
            }
            default -> throw new ServiceException("未知知识库资源");
        }
        String base = " " + from + q.where;
        long total = db.queryForObject("SELECT COUNT(*)" + base, Long.class, q.args.toArray());
        int size = Math.clamp(Integer.parseInt(filters.getOrDefault("pageSize", "10")), 1, 500);
        int page = Math.max(1, Integer.parseInt(filters.getOrDefault("pageNum", "1")));
        q.args.add(size);
        q.args.add((long) (page - 1) * size);
        var rows = db.queryForList("SELECT " + fields + base + " ORDER BY " + order + " LIMIT ? OFFSET ?", q.args.toArray());
        return Map.of("rows", rows, "total", total);
    }

    /** 获取原始 JSON、数据集版本和由本行产生的知识。 */
    public Map<String, Object> record(long id) {
        var result = db.queryForMap("SELECT a.*,d.dataset_name,d.dataset_version,d.source_url " + RECORDS + " WHERE a.record_id=?", id);
        result.put("entities", db.queryForList("""
                SELECT DISTINCT e.entity_id,e.entity_name FROM medkg_kg_entity_attribute a
                JOIN medkg_kg_entity e USING(entity_id) WHERE a.record_id=?
                """, id));
        return result;
    }

    /** 获取别名、属性和一度邻居，完整关系通过分页接口查询。 */
    public Map<String, Object> entity(long id) {
        var result = db.queryForMap("SELECT e.*,k.type_name,k.color FROM medkg_kg_entity e JOIN medkg_kg_entity_type k USING(type_id) WHERE entity_id=?", id);
        result.put("aliases", db.queryForList("SELECT * FROM medkg_kg_entity_alias WHERE entity_id=?", id));
        result.put("attributes", db.queryForList("""
                SELECT a.*,t.attribute_name FROM medkg_kg_entity_attribute a JOIN medkg_kg_attribute_type t USING(attribute_type_id)
                WHERE a.entity_id=? ORDER BY t.sort_order,a.attribute_id
                """, id));
        result.put("edges", db.queryForList("SELECT " + EDGE_FIELDS + ",ht.color head_color,tt.color tail_color " + EDGES + """
                JOIN medkg_kg_entity_type ht ON ht.type_id=h.type_id JOIN medkg_kg_entity_type tt ON tt.type_id=t.type_id
                WHERE r.source_entity_id=? OR r.target_entity_id=? ORDER BY r.relation_id LIMIT 100
                """, id, id));
        return result;
    }

    static String prefix(String section) {
        return switch (section) {
            case "entityTypes" -> "type";
            case "attributeTypes" -> "attribute";
            case "relationTypes" -> "relation";
            default -> throw new ServiceException("未知类型");
        };
    }

    static String table(String section) {
        return section.equals("entityTypes") ? "entity_type" : prefix(section) + "_type";
    }

    private static class Query {
        private final Map<String, String> filters;
        private final List<Object> args = new ArrayList<>();
        private String where = " WHERE 1=1";

        Query(Map<String, String> filters) {
            this.filters = filters;
        }

        void equal(String key, String column) {
            String value = filters.get(key);
            if (value != null && !value.isBlank()) {
                where += " AND " + column + "=?";
                args.add(value);
            }
        }

        void like(String first, String second) {
            String term = filters.getOrDefault("keyword", "").strip();
            if (!term.isBlank()) {
                where += " AND (" + first + " LIKE ? OR " + second + " LIKE ?)";
                args.add("%" + term + "%");
                args.add("%" + term + "%");
            }
        }

        void names() {
            String term = filters.getOrDefault("keyword", "").strip();
            if (!term.isBlank()) {
                where += " AND (e.entity_name LIKE ? OR e.entity_code=? OR EXISTS "
                        + "(SELECT 1 FROM medkg_kg_entity_alias x WHERE x.entity_id=e.entity_id AND x.alias_name LIKE ?))";
                args.add("%" + term + "%");
                args.add(term);
                args.add("%" + term + "%");
            }
        }
    }
}

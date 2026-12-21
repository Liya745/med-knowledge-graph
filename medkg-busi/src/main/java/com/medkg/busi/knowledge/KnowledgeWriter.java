package com.medkg.busi.knowledge;

import com.alibaba.fastjson2.JSON;
import com.medkg.busi.knowledge.MedicalParser.*;
import com.medkg.common.exception.ServiceException;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;

/** 一个导入任务独享缓存；分批写入并用业务唯一键复用已存在的实体和关系。 */
final class KnowledgeWriter {
    private final JdbcTemplate db;
    private final Map<String, Long> types = new HashMap<>();
    private final Map<String, Long> attributes = new HashMap<>();
    private final Map<String, Long> relations = new HashMap<>();
    private final Map<Node, Long> nodes = new HashMap<>();
    private final Set<String> names;

    KnowledgeWriter(JdbcTemplate db, Set<String> names) {
        this.db = db;
        this.names = names;
        load("entity_type", "type", types);
        load("attribute_type", "attribute", attributes);
        load("relation_type", "relation", relations);
        db.query("SELECT type_code,normalized_name,entity_id FROM medkg_kg_entity JOIN medkg_kg_entity_type USING(type_id)", rs -> {
            nodes.put(new Node(rs.getString(1), rs.getString(2)), rs.getLong(3));
        });
        db.query("""
                SELECT type_code,a.normalized_name,a.entity_id FROM medkg_kg_entity_alias a
                JOIN medkg_kg_entity e USING(entity_id) JOIN medkg_kg_entity_type t USING(type_id)
                WHERE a.alias_type='MERGED'
                """, rs -> {
            nodes.putIfAbsent(new Node(rs.getString(1), rs.getString(2)), rs.getLong(3));
        });
    }

    private void load(String table, String prefix, Map<String, Long> ids) {
        String key = table.equals("entity_type") ? "type_id" : table + "_id";
        String sql = "SELECT " + prefix + "_code," + key + " FROM medkg_kg_" + table + " WHERE status='ENABLED'";
        db.query(sql, rs -> {
            ids.put(rs.getString(1), rs.getLong(2));
        });
    }

    private long id(Map<String, Long> ids, String code) {
        if (!ids.containsKey(code)) {
            throw new ServiceException("请初始化并启用类型 " + code);
        }
        return ids.get(code);
    }

    /** 多值 INSERT 控制单次参数量，避免每行往返数据库。 */
    private void insert(String table, String columns, List<Object[]> rows) {
        for (int start = 0; start < rows.size(); start += 500) {
            List<Object[]> part = rows.subList(start, Math.min(rows.size(), start + 500));
            String values = "(" + marks(part.getFirst().length) + ")";
            String sql = "INSERT INTO medkg_kg_" + table + "(" + columns + ") VALUES "
                    + String.join(",", Collections.nCopies(part.size(), values));
            String first = columns.split(",")[0];
            db.update(sql + " ON DUPLICATE KEY UPDATE " + first + "=" + first, part.stream().flatMap(Arrays::stream).toArray());
        }
    }

    private String marks(int count) {
        return String.join(",", Collections.nCopies(count, "?"));
    }

    private void createNodes(Set<Node> missing) {
        if (missing.isEmpty()) {
            return;
        }
        List<Object[]> rows = new ArrayList<>();
        for (Node node : missing) {
            rows.add(new Object[]{UUID.randomUUID().toString(), id(types, node.type()), node.name(), node.name()});
        }
        insert("entity", "entity_code,type_id,entity_name,normalized_name", rows);
        Object[] values = missing.stream().map(Node::name).distinct().toArray();
        db.query("""
                SELECT type_code,normalized_name,entity_id FROM medkg_kg_entity JOIN medkg_kg_entity_type USING(type_id)
                WHERE normalized_name IN (%s)
                """.formatted(marks(values.length)), rs -> {
            nodes.putIfAbsent(new Node(rs.getString(1), rs.getString(2)), rs.getLong(3));
        }, values);
    }

    private record Link(long head, long type, long tail) {
    }

    /** 原始记录、知识和证据在同一批事务中提交。 */
    void write(long dataset, List<Row> rows) {
        List<Object[]> records = new ArrayList<>();
        Map<Integer, Knowledge> parsed = new LinkedHashMap<>();
        Set<Node> missing = new LinkedHashSet<>();
        for (Row row : rows) {
            String reason = row.reason();
            boolean invalid = row.quality().equals("INVALID");
            if (!invalid) {
                Knowledge k = new Knowledge(row.name(), JSON.parseObject(row.json()), names);
                parsed.put(row.line(), k);
                missing.add(k.disease);
                for (Edge edge : k.edges) {
                    missing.add(edge.head());
                    missing.add(edge.tail());
                }
                if (!k.warnings.isEmpty()) {
                    reason = (reason == null ? "" : reason + "，") + String.join("，", k.warnings);
                }
            }
            String quality = invalid ? "INVALID" : reason == null ? "VALID" : "REVIEW";
            records.add(new Object[]{dataset, row.line(), row.external(), row.name(), row.json(), row.hash(),
                    invalid ? "SKIPPED" : "SUCCESS", quality, reason});
        }
        insert("record", "dataset_id,line_number,external_id,record_name,raw_content,content_sha256,process_status,quality_status,error_message", records);
        missing.removeAll(nodes.keySet());
        createNodes(missing);
        Map<Integer, Long> recordIds = new HashMap<>();
        db.query("SELECT line_number,record_id FROM medkg_kg_record WHERE dataset_id=? AND line_number BETWEEN ? AND ?", rs -> {
            recordIds.put(rs.getInt(1), rs.getLong(2));
        }, dataset, rows.getFirst().line(), rows.getLast().line());
        List<Object[]> properties = new ArrayList<>();
        Map<Link, Object[]> links = new LinkedHashMap<>();
        Map<Link, List<Object[]>> evidence = new LinkedHashMap<>();
        parsed.forEach((line, k) -> {
            Long record = Objects.requireNonNull(recordIds.get(line));
            k.attributes.forEach((field, value) -> properties.add(new Object[]{nodes.get(k.disease),
                    id(attributes, MedicalParser.attributeCode(field)), value, record, field}));
            for (Edge edge : k.edges) {
                Link link = new Link(nodes.get(edge.head()), id(relations, edge.relation()), nodes.get(edge.tail()));
                if (link.head() == link.tail()) {
                    continue;
                }
                links.put(link, new Object[]{link.head(), link.type(), link.tail(),
                        id(types, edge.head().type()), id(types, edge.tail().type())});
                evidence.computeIfAbsent(link, ignored -> new ArrayList<>()).add(new Object[]{null, record, edge.field(),
                        edge.tail().name(), "RULE"});
            }
        });
        insert("entity_attribute", "entity_id,attribute_type_id,attribute_value,record_id,source_field", properties);
        insert("relation", "source_entity_id,relation_type_id,target_entity_id,source_type_id,target_type_id", new ArrayList<>(links.values()));
        if (links.isEmpty()) {
            return;
        }
        List<Object[]> proofs = new ArrayList<>();
        Object[] heads = links.keySet().stream().map(Link::head).distinct().toArray();
        db.query("""
                SELECT relation_id,source_entity_id,relation_type_id,target_entity_id FROM medkg_kg_relation
                WHERE source_entity_id IN (%s)
                """.formatted(marks(heads.length)), rs -> {
            var pending = evidence.remove(new Link(rs.getLong(2), rs.getLong(3), rs.getLong(4)));
            if (pending != null) {
                for (Object[] proof : pending) {
                    proof[0] = rs.getLong(1);
                    proofs.add(proof);
                }
            }
        }, heads);
        if (!evidence.isEmpty()) {
            throw new ServiceException("有关系未能关联证据，已回滚当前批次");
        }
        insert("evidence", "relation_id,record_id,source_field,evidence_text,extraction_method", proofs);
    }
}

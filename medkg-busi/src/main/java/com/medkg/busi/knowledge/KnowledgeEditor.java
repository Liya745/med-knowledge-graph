package com.medkg.busi.knowledge;

import com.medkg.common.exception.ServiceException;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 后台知识维护。类型编码稳定，修改展示名称不影响自动导入。 */
@Service
public class KnowledgeEditor {
    private final JdbcTemplate db;

    public KnowledgeEditor(DataSource source) {
        db = new JdbcTemplate(source);
    }

    private String text(Map<String, String> form, String key) {
        String value = form.get(key);
        if (value == null || value.isBlank()) {
            throw new ServiceException("缺少字段 " + key);
        }
        return value.strip();
    }

    private long number(Map<String, String> form, String key) {
        try {
            return Long.parseLong(text(form, key));
        } catch (NumberFormatException ex) {
            throw new ServiceException("无效编号 " + key);
        }
    }

    /** 新建类型或修改展示字段，已建立关系的端点类型保持稳定。 */
    public void saveType(String section, Map<String, String> form) {
        String table = KnowledgeQuery.table(section);
        String prefix = KnowledgeQuery.prefix(section);
        String key = section.equals("entityTypes") ? "type_id" : table + "_id";
        String name = text(form, "name");
        String status = text(form, "status");
        String description = form.get("description");
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put(prefix + "_name", name);
        fields.put("status", status);
        fields.put("description", description);
        if (!Set.of("ENABLED","DISABLED").contains(status)) {
            throw new ServiceException("类型状态无效");
        }
        if (section.equals("entityTypes")) {
            fields.put("color", form.get("color"));
            fields.put("icon", form.get("icon"));
        }
        if (section.equals("relationTypes")) {
            fields.put("reverse_name", form.get("reverse_name"));
        } else {
            fields.put("sort_order", Integer.parseInt(form.getOrDefault("sort_order", "0")));
        }
        if (section.equals("attributeTypes")) {
            fields.put("data_type", text(form, "data_type"));
        }
        if (form.containsKey("id")) {
            String set = String.join("=?,", fields.keySet()) + "=?";
            fields.put("id", number(form, "id"));
            db.update("UPDATE medkg_kg_" + table + " SET " + set + " WHERE " + key + "=?", fields.values().toArray());
            return;
        }
        String code = text(form, "code");
        if (!code.matches("[A-Z][A-Z0-9_]{0,63}")) {
            throw new ServiceException("编码须以大写字母开头，仅支持大写字母、数字和下划线");
        }
        fields.put(prefix + "_code", code);
        if (section.equals("relationTypes")) {
            fields.put("source_type_id", number(form, "source_type_id"));
            fields.put("target_type_id", number(form, "target_type_id"));
            fields.put("is_directed", number(form, "is_directed"));
        }
        String columns = String.join(",", fields.keySet());
        String marks = String.join(",", Collections.nCopies(fields.size(), "?"));
        db.update("INSERT INTO medkg_kg_" + table + "(" + columns + ") VALUES (" + marks + ")", fields.values().toArray());
    }

    /** 实体和人工补充信息默认待审核，修改后重新审核。 */
    @Transactional
    public void save(String section, Map<String, String> form) {
        long id = form.containsKey("id") ? number(form, "id") : 0;
        switch (section) {
            case "entities" -> {
                String name = text(form, "name");
                String normal = MedicalParser.normalize(name);
                if (id == 0) {
                    db.update("""
                            INSERT INTO medkg_kg_entity(entity_code,type_id,entity_name,normalized_name,description)
                            VALUES(?,?,?,?,?)
                            """, UUID.randomUUID().toString(), number(form,"type_id"), name, normal, form.get("description"));
                } else {
                    String old = db.queryForObject("SELECT normalized_name FROM medkg_kg_entity WHERE entity_id=? FOR UPDATE", String.class, id);
                    db.update("""
                            UPDATE medkg_kg_entity SET entity_name=?,normalized_name=?,description=?,review_status='PENDING'
                            WHERE entity_id=?
                            """, name, normal, form.get("description"), id);
                    if (!normal.equals(old)) {
                        remember(id, old);
                    }
                }
            }
            case "aliases" -> {
                String alias = text(form, "name");
                db.update("""
                        INSERT INTO medkg_kg_entity_alias(entity_id,alias_name,normalized_name,alias_type) VALUES(?,?,?,'MANUAL')
                        """, number(form,"entity_id"), alias, MedicalParser.normalize(alias));
            }
            case "attributes" -> {
                if (id == 0) {
                    db.update("""
                            INSERT INTO medkg_kg_entity_attribute(entity_id,attribute_type_id,attribute_value,source_field)
                            VALUES(?,?,?,'manual')
                            """, number(form,"entity_id"), number(form,"attribute_type_id"), text(form,"value"));
                } else {
                    db.update("""
                            UPDATE medkg_kg_entity_attribute SET attribute_value=?,review_status='PENDING' WHERE attribute_id=?
                            """, text(form,"value"), id);
                }
            }
            case "relations" -> saveRelation(id, form);
            default -> throw new ServiceException("未知编辑对象");
        }
    }

    private void saveRelation(long id, Map<String, String> form) {
        long type = number(form,"relation_type_id");
        long head = number(form,"source_entity_id");
        long tail = number(form,"target_entity_id");
        var info = db.queryForMap("""
                SELECT source_type_id,target_type_id,is_directed FROM medkg_kg_relation_type
                WHERE relation_type_id=? AND status='ENABLED'
                """, type);
        if (head == tail) {
            throw new ServiceException("请使用两个不同实体");
        }
        if ("0".equals(info.get("is_directed").toString()) && info.get("source_type_id").equals(info.get("target_type_id")) && head > tail) {
            long swap = head;
            head = tail;
            tail = swap;
        }
        if (id == 0) {
            db.update("""
                    INSERT INTO medkg_kg_relation(source_entity_id,relation_type_id,target_entity_id,source_type_id,target_type_id)
                    VALUES(?,?,?,?,?)
                    """, head, type, tail, info.get("source_type_id"), info.get("target_type_id"));
        } else {
            if (db.queryForObject("SELECT COUNT(*) FROM medkg_kg_evidence WHERE relation_id=?", Long.class, id) > 0) {
                throw new ServiceException("有证据的关系请先驳回，再建立修正关系");
            }
            db.update("""
                    UPDATE medkg_kg_relation SET source_entity_id=?,relation_type_id=?,target_entity_id=?,
                    source_type_id=?,target_type_id=?,review_status='PENDING' WHERE relation_id=?
                    """, head, type, tail, info.get("source_type_id"), info.get("target_type_id"), id);
        }
    }

    /** 审核原始记录、实体、属性或关系。 */
    public void review(String section, long id, boolean approve) {
        String state = approve ? "APPROVED" : "REJECTED";
        switch (section) {
            case "records" -> db.update("""
                    UPDATE medkg_kg_record SET quality_status=? WHERE record_id=? AND process_status='SUCCESS'
                    """, approve ? "VALID" : "INVALID", id);
            case "entities" -> db.update("UPDATE medkg_kg_entity SET review_status=? WHERE entity_id=?", state, id);
            case "relations" -> db.update("UPDATE medkg_kg_relation SET review_status=? WHERE relation_id=?", state, id);
            case "attributes" -> db.update("UPDATE medkg_kg_entity_attribute SET review_status=? WHERE attribute_id=?", state, id);
            default -> throw new ServiceException("未知审核对象");
        }
    }

    /** 删除人工别名、属性或指定关系，关系的证据一同解除。 */
    @Transactional
    public void remove(String section, long id) {
        switch (section) {
            case "aliases" -> db.update("DELETE FROM medkg_kg_entity_alias WHERE alias_id=? AND alias_type<>'MERGED'", id);
            case "attributes" -> db.update("DELETE FROM medkg_kg_entity_attribute WHERE attribute_id=? AND record_id IS NULL", id);
            case "relations" -> {
                db.update("DELETE FROM medkg_kg_evidence WHERE relation_id=?", id);
                db.update("DELETE FROM medkg_kg_relation WHERE relation_id=?", id);
            }
            default -> throw new ServiceException("未知删除对象");
        }
    }

    private void remember(long target, String name) {
        db.update("""
                INSERT INTO medkg_kg_entity_alias(entity_id,alias_name,normalized_name,alias_type) VALUES(?,?,?,'MERGED')
                ON DUPLICATE KEY UPDATE alias_type='MERGED'
                """, target, name, name);
    }

    /** 合并同类型实体，迁移所有引用；属性冲突或自关联会回滚整次合并。 */
    @Transactional
    public void merge(long source, long target) {
        var pair = db.queryForList("SELECT * FROM medkg_kg_entity WHERE entity_id IN (?,?) ORDER BY entity_id FOR UPDATE", source, target);
        if (pair.size() != 2 || !pair.getFirst().get("type_id").equals(pair.getLast().get("type_id"))) {
            throw new ServiceException("请选择两个不同的同类型实体");
        }
        var original = pair.get(source < target ? 0 : 1);
        db.update("""
                DELETE a FROM medkg_kg_entity_alias a JOIN medkg_kg_entity_alias b ON a.normalized_name=b.normalized_name
                WHERE a.entity_id=? AND b.entity_id=?
                """, source, target);
        db.update("UPDATE medkg_kg_entity_alias SET entity_id=? WHERE entity_id=?", target, source);
        remember(target, original.get("normalized_name").toString());
        db.update("UPDATE medkg_kg_entity_attribute SET entity_id=? WHERE entity_id=?", target, source);
        for (var row : db.queryForList("""
                SELECT * FROM medkg_kg_relation WHERE source_entity_id=? OR target_entity_id=? FOR UPDATE
                """, source, source)) {
            long head = Long.parseLong(row.get("source_entity_id").toString());
            long tail = Long.parseLong(row.get("target_entity_id").toString());
            head = head == source ? target : head;
            tail = tail == source ? target : tail;
            if (head == tail) {
                throw new ServiceException("合并会产生自关联，请先处理两个实体之间的关系");
            }
            var same = db.queryForList("""
                    SELECT relation_id FROM medkg_kg_relation WHERE source_entity_id=? AND relation_type_id=? AND target_entity_id=?
                    """, Long.class, head, row.get("relation_type_id"), tail);
            Object oldId = row.get("relation_id");
            if (same.isEmpty()) {
                db.update("UPDATE medkg_kg_relation SET source_entity_id=?,target_entity_id=?,review_status='PENDING' WHERE relation_id=?",
                        head, tail, oldId);
            } else {
                db.update("UPDATE medkg_kg_evidence SET relation_id=? WHERE relation_id=?", same.getFirst(), oldId);
                db.update("DELETE FROM medkg_kg_relation WHERE relation_id=?", oldId);
            }
        }
        db.update("DELETE FROM medkg_kg_entity WHERE entity_id=?", source);
    }
}

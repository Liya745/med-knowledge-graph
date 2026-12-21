package com.medkg.busi.knowledge;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.medkg.busi.collection.registry.ManifestScanner;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.*;

/** 按 medical.json 的字段语义提取候选知识；原始对象保持完整。 */
final class MedicalParser {
    private static final Map<String, String> TEXT = Map.of(
            "desc", "DESCRIPTION", "cause", "CAUSE", "prevent", "PREVENTION",
            "easy_get", "SUSCEPTIBLE_POPULATION", "get_way", "TRANSMISSION", "get_prob", "PREVALENCE",
            "cure_lasttime", "TREATMENT_DURATION", "cured_prob", "CURE_RATE", "cost_money", "TREATMENT_COST",
            "yibao_status", "INSURANCE_STATUS");

    private record Field(String key, String type, String relation) {
    }

    private static final List<Field> LINKS = List.of(
            new Field("symptom", "SYMPTOM", "HAS_SYMPTOM"),
            new Field("acompany", "DISEASE", "ASSOCIATED_DISEASE"),
            new Field("check", "EXAMINATION", "RELATED_EXAMINATION"),
            new Field("cure_department", "DEPARTMENT", "VISIT_DEPARTMENT"),
            new Field("cure_way", "TREATMENT", "RELATED_TREATMENT"),
            new Field("common_drug", "DRUG", "COMMON_DRUG"),
            new Field("recommand_drug", "DRUG", "RECOMMENDED_DRUG"),
            new Field("do_eat", "FOOD", "SUITABLE_FOOD"),
            new Field("not_eat", "FOOD", "AVOID_FOOD"),
            new Field("recommand_eat", "RECIPE", "RELATED_RECIPE"));

    record Node(String type, String name) {
    }

    record Edge(Node head, String relation, Node tail, String field) {
    }

    record Row(int line, String external, String name, String json, byte[] hash, String quality, String reason) {
    }

    static String normalize(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC).strip().replaceAll("[\\s　]+", " ");
    }

    /** 第一遍只统计名称，避免同名记录因先后顺序获得不同审核状态。 */
    static Map<String, Integer> names(String content) {
        Map<String, Integer> names = new HashMap<>();
        content.lines().forEach(line -> {
            try {
                JSONObject object = JSON.parseObject(line);
                if (object != null && object.get("name") instanceof String name) {
                    names.merge(normalize(name), 1, Integer::sum);
                }
            } catch (RuntimeException ignored) {
                // 原始行在第二遍登记为 INVALID。
            }
        });
        return names;
    }

    static Row parse(int number, String line, Map<String, Integer> names, Set<String> ids) {
        byte[] hash = ManifestScanner.digest(line.getBytes(StandardCharsets.UTF_8));
        String name = null;
        String external = null;
        String json = line;
        try {
            JSONObject obj = JSON.parseObject(line);
            if (obj == null || !JSON.isValidObject(line)) {
                throw new IllegalArgumentException();
            }
            name = obj.get("name") instanceof String text ? normalize(text) : "";
            if (obj.get("_id") instanceof JSONObject key) {
                external = key.getString("$oid");
            }
        } catch (RuntimeException ex) {
            json = JSON.toJSONString(Map.of("invalidLine", line));
            return new Row(number, null, null, json, hash, "INVALID", "无法解析 JSON 对象");
        }
        if (external != null && (external.length() > 128 || external.isBlank() || !ids.add(external))) {
            return new Row(number, null, null, json, hash, "INVALID", "原始 ID 无效或重复");
        }
        if (name.isBlank() || name.length() > 255 || "无标题文档".equals(name)) {
            return new Row(number, external, name.length() > 255 ? null : name, json, hash, "INVALID", "名称缺失或无效");
        }
        String reason = names.getOrDefault(name, 0) > 1 ? "同名记录，请核对属性" : null;
        return new Row(number, external, name, json, hash, reason == null ? "VALID" : "REVIEW", reason);
    }

    /** 批内提取结果。关系携带精确数组位置，便于定位原始证据。 */
    static final class Knowledge {
        final Map<String, String> attributes = new LinkedHashMap<>();
        final List<Edge> edges = new ArrayList<>();
        final Set<String> warnings = new LinkedHashSet<>();
        final Node disease;

        Knowledge(String name, JSONObject raw, Set<String> names) {
            disease = new Node("DISEASE", name);
            TEXT.forEach((field, type) -> {
                if (raw.get(field) instanceof String text && !text.isBlank()) {
                    attributes.put(field, text.strip());
                }
            });
            List<String> category = strings(raw.get("category"));
            if (!category.isEmpty()) {
                attributes.put("category", String.join(" / ", category));
            }
            for (Field field : LINKS) {
                if (raw.get(field.key()) == null) {
                    continue;
                }
                if (!(raw.get(field.key()) instanceof JSONArray values)) {
                    warnings.add(field.key() + " 类型异常");
                    continue;
                }
                Set<String> seen = new HashSet<>();
                for (int i = 0; i < values.size(); i++) {
                    String value = values.get(i) instanceof String text ? normalize(text) : "";
                    if (value.isBlank() || value.length() > 255 || value.equals(name) || value.equals("无标题文档")) {
                        warnings.add(field.key() + " 空值、异常或自关联");
                        continue;
                    }
                    if (!seen.add(value)) {
                        continue;
                    }
                    if (!field.type().equals("DISEASE") && names.contains(value)) {
                        warnings.add("名称跨类型：" + value);
                    }
                    edges.add(new Edge(disease, field.relation(), new Node(field.type(), value), field.key() + "[" + i + "]"));
                }
            }
            // 只有“厂商+通用名(通用名)”能够明确拆分时才生成生产关系候选。
            if (raw.get("drug_detail") instanceof JSONArray drugs) {
                for (int i = 0; i < drugs.size(); i++) {
                    String detail = drugs.getString(i);
                    if (detail == null || !detail.endsWith(")") || detail.lastIndexOf('(') < 1) {
                        continue;
                    }
                    String drug = detail.substring(detail.lastIndexOf('(') + 1, detail.length() - 1).strip();
                    String suffix = drug + "(" + drug + ")";
                    if (drug.isBlank() || !detail.endsWith(suffix)) {
                        continue;
                    }
                    String producer = normalize(detail.substring(0, detail.length() - suffix.length()));
                    if (!producer.isBlank() && producer.length() <= 255 && drug.length() <= 255) {
                        edges.add(new Edge(new Node("DRUG", normalize(drug)), "PRODUCED_BY",
                                new Node("MANUFACTURER", producer), "drug_detail[" + i + "]"));
                    }
                }
            }
            List<String> departments = strings(raw.get("cure_department"));
            if (departments.size() == 2 && category.size() >= 2 && category.subList(category.size() - 2, category.size()).equals(departments)
                    && !departments.get(0).equals(departments.get(1))) {
                edges.add(new Edge(new Node("DEPARTMENT", departments.get(1)), "PARENT_DEPARTMENT",
                        new Node("DEPARTMENT", departments.get(0)), "cure_department"));
            }
        }

        private List<String> strings(Object value) {
            if (!(value instanceof JSONArray array)) {
                return List.of();
            }
            List<String> values = new ArrayList<>();
            for (Object element : array) {
                if (!(element instanceof String s) || s.isBlank() || s.length() > 255) {
                    return List.of();
                }
                values.add(normalize(s));
            }
            return values;
        }
    }

    static String attributeCode(String field) {
        return "category".equals(field) ? "CATEGORY" : TEXT.get(field);
    }
}

package com.medkg.busi.portal;

import com.medkg.common.exception.ServiceException;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** 供访客查询的只读图，每条关系在两端索引，保留原始方向。 */
@Service
public class PortalGraph {
    /** 实体编号、名称、类别和直接关联数。 */
    public record Node(long id, String name, String type, String label, int degree) {
    }

    /** 连线的方向以数据库中的头、尾实体为准。 */
    public record Edge(long id, long source, long target, String name) {
        long other(long id) {
            return source == id ? target : source;
        }
    }

    /** 邻接索引只在构建完成后整体替换，避免每次路径查询扫描全库。 */
    private static class Index {
        final Map<Long, Node> nodes = new LinkedHashMap<>();
        final Map<Long, List<Edge>> links = new HashMap<>();
        final Map<Long, List<String>> aliases = new HashMap<>();
        final Map<String, String> types = new LinkedHashMap<>();
        long relationCount;
        long expires;

        Node node(long id) {
            Node result = nodes.get(id);
            if (result == null) {
                throw new ServiceException("未找到该实体");
            }
            return result;
        }

        List<Edge> neighbors(long id) {
            return links.getOrDefault(id, List.of());
        }
    }

    private final JdbcTemplate db;
    private volatile Index cached;

    public PortalGraph(DataSource source) {
        db = new JdbcTemplate(source);
    }

    private synchronized Index graph() {
        if (cached != null && cached.expires > System.currentTimeMillis()) {
            return cached;
        }
        Index index = new Index();
        db.query("""
                SELECT e.entity_id,e.entity_name,t.type_code,t.type_name FROM medkg_kg_entity e
                JOIN medkg_kg_entity_type t USING(type_id)
                WHERE e.status='ENABLED' AND t.status='ENABLED' AND e.review_status<>'REJECTED'
                ORDER BY t.sort_order,e.entity_id
                """, rs -> {
            long id = rs.getLong(1);
            index.nodes.put(id, new Node(id, rs.getString(2), rs.getString(3), rs.getString(4), 0));
            index.types.put(rs.getString(3), rs.getString(4));
        });
        db.query("SELECT entity_id,alias_name FROM medkg_kg_entity_alias WHERE review_status<>'REJECTED'", rs -> {
            index.aliases.computeIfAbsent(rs.getLong(1), ignored -> new ArrayList<>()).add(rs.getString(2));
        });
        db.query("""
                SELECT r.relation_id,r.source_entity_id,r.target_entity_id,t.relation_name
                FROM medkg_kg_relation r JOIN medkg_kg_relation_type t USING(relation_type_id)
                WHERE r.status='ENABLED' AND t.status='ENABLED' AND r.review_status<>'REJECTED'
                ORDER BY r.relation_id
                """, rs -> {
            Edge edge = new Edge(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getString(4));
            if (index.nodes.containsKey(edge.source) && index.nodes.containsKey(edge.target)) {
                index.links.computeIfAbsent(edge.source, ignored -> new ArrayList<>()).add(edge);
                index.links.computeIfAbsent(edge.target, ignored -> new ArrayList<>()).add(edge);
                index.relationCount++;
            }
        });
        index.nodes.replaceAll((id, n) -> new Node(id, n.name, n.type, n.label, index.neighbors(id).size()));
        index.expires = System.currentTimeMillis() + 60000;
        cached = index;
        return index;
    }

    /** 统计可见实体和关系。 */
    public Map<String, Object> stats() {
        Index g = graph();
        return Map.of("nodes", g.nodes.size(), "edges", g.relationCount, "types", g.types);
    }

    /** 名称精确匹配优先，其次考虑别名、前缀与包含匹配。 */
    public Map<String, Object> search(String keyword, String type, boolean exact, int page) {
        Index g = graph();
        String term = keyword.strip().toLowerCase(Locale.ROOT);
        List<Node> matches = new ArrayList<>();
        Map<Long, Integer> scores = new HashMap<>();
        for (Node node : g.nodes.values()) {
            if (!type.isBlank() && !type.equals(node.type)) {
                continue;
            }
            int rank = match(node.name, term);
            for (String alias : g.aliases.getOrDefault(node.id, List.of())) {
                rank = Math.min(rank, match(alias, term));
            }
            if (rank == 0 || !exact && rank < 3) {
                scores.put(node.id, rank);
                matches.add(node);
            }
        }
        matches.sort(Comparator.comparingInt((Node n) -> scores.get(n.id)).thenComparing(Comparator.comparingInt(Node::degree).reversed()));
        int offset = Math.clamp(((long) page - 1) * 12, 0, matches.size());
        return Map.of("total", matches.size(), "rows", matches.subList(offset, Math.min(matches.size(), offset + 12)));
    }

    private int match(String name, String term) {
        String value = name.toLowerCase(Locale.ROOT);
        if (value.equals(term)) {
            return 0;
        }
        if (value.startsWith(term)) {
            return 1;
        }
        return value.contains(term) ? 2 : 3;
    }

    /** 返回实体属性和一度邻居，页面按类型和方向筛选。 */
    public Map<String, Object> detail(long id) {
        Index g = graph();
        Node node = g.node(id);
        var attributes = db.queryForList("""
                SELECT t.attribute_name AS name,a.attribute_value AS content FROM medkg_kg_entity_attribute a
                JOIN medkg_kg_attribute_type t USING(attribute_type_id)
                LEFT JOIN medkg_kg_record r USING(record_id)
                WHERE a.entity_id=? AND a.review_status<>'REJECTED' AND t.status='ENABLED'
                AND (r.quality_status IS NULL OR r.quality_status<>'INVALID')
                ORDER BY t.sort_order,a.attribute_id
                """, id);
        var result = new LinkedHashMap<String, Object>();
        result.put("entity", node);
        result.put("summary", db.queryForObject("SELECT description FROM medkg_kg_entity WHERE entity_id=?", String.class, id));
        result.put("aliases", g.aliases.getOrDefault(id, List.of()));
        result.put("attributes", attributes);
        result.putAll(network(g, g.neighbors(id)));
        return result;
    }

    private Map<String, Object> network(Index g, Collection<Edge> edges) {
        Set<Node> nodes = new LinkedHashSet<>();
        for (Edge edge : edges) {
            nodes.add(g.node(edge.source));
            nodes.add(g.node(edge.target));
        }
        return Map.of("nodes", nodes, "edges", edges);
    }

    /** 两个实体共享的邻居及对应关系。 */
    public Map<String, Object> common(long a, long b) {
        Index g = graph();
        g.node(a);
        g.node(b);
        Set<Long> left = new HashSet<>();
        g.neighbors(a).forEach(e -> left.add(e.other(a)));
        Set<Long> shared = new LinkedHashSet<>();
        List<Edge> edges = new ArrayList<>();
        for (Edge e : g.neighbors(b)) {
            if (left.contains(e.other(b))) {
                shared.add(e.other(b));
                edges.add(e);
            }
        }
        g.neighbors(a).stream().filter(e -> shared.contains(e.other(a))).forEach(edges::add);
        return network(g, edges);
    }

    /** 在双向邻接表上求最短距离，沿距离递减的连线枚举至多五条等长路径。 */
    public List<List<Edge>> paths(long a, long b, int depth) {
        Index g = graph();
        g.node(a);
        g.node(b);
        if (a == b || depth < 1 || depth > 5) {
            throw new ServiceException("请选择两个不同的实体，查询深度为 1 至 5 层");
        }
        Map<Long, Integer> distances = new HashMap<>();
        Queue<Long> queue = new ArrayDeque<>();
        distances.put(b, 0);
        queue.add(b);
        while (!queue.isEmpty() && !distances.containsKey(a)) {
            long current = queue.remove();
            int next = distances.get(current) + 1;
            if (next > depth) {
                break;
            }
            for (Edge edge : g.neighbors(current)) {
                long neighbor = edge.other(current);
                if (distances.putIfAbsent(neighbor, next) == null) {
                    queue.add(neighbor);
                }
            }
        }
        List<List<Edge>> result = new ArrayList<>();
        if (distances.containsKey(a)) {
            trace(g, distances, a, new ArrayList<>(), result);
        }
        return result;
    }

    private void trace(Index g, Map<Long, Integer> distances, long id, List<Edge> path, List<List<Edge>> result) {
        if (distances.get(id) == 0) {
            result.add(List.copyOf(path));
            return;
        }
        for (Edge edge : g.neighbors(id)) {
            if (result.size() >= 5) {
                break;
            }
            long next = edge.other(id);
            if (distances.getOrDefault(next, -1) == distances.get(id) - 1) {
                path.add(edge);
                trace(g, distances, next, path, result);
                path.removeLast();
            }
        }
    }

    /** 返回每条路径所需的节点，方向与原有关系一致。 */
    public List<Map<String, Object>> routes(long a, long b, int depth) {
        Index g = graph();
        return paths(a, b, depth).stream().map(edges -> network(g, edges)).toList();
    }
}

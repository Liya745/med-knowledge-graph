package com.medkg.busi.collection.mapper;

import com.medkg.busi.collection.registry.CollectorManifest;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/** 采集管理数据访问。所有写入使用平台生成的主键或稳定编码。 */
public interface CollectionMapper {
    /** 复用列表条件，冻结全部匹配的原件 ID。 */
    List<Long> selectedIds(Map<String, String> filters);

    /** 来源列表与关联的采集器数量。 */
    List<Map<String, Object>> sources(Map<String, String> filters);

    /** 仅修改来源开关，保留单个采集器的配置。 */
    int setSourceStatus(@Param("id") long id, @Param("status") String status);

    /** 跨批次查询原件。 */
    List<Map<String, Object>> rawItems(Map<String, String> filters);

    /** 查找原件及其所属文章。 */
    Map<String, Object> rawItem(long id);

    List<Map<String, Object>> collectors(@Param("sourceId") Long sourceId, @Param("keyword") String keyword,
            @Param("status") String status);

    Map<String, Object> collector(@Param("id") long id, @Param("lock") boolean lock);

    List<Map<String, Object>> lockRegistry();

    void saveSource(CollectorManifest.Source source);

    void saveCollector(CollectorManifest manifest);

    void markFile(@Param("id") long id, @Param("state") String state, @Param("message") String message);

    int changeStatus(@Param("id") long id, @Param("status") String status);

    int activeCount(long id);

    void createBatch(@Param("id") long id, @Param("number") String number, @Param("version") String version, @Param("user") String user);

    long batchId(String number);

    int started(@Param("id") long id, @Param("run") String run);

    int heartbeat(long id);

    int recover();

    int finish(Map<String, Object> result);

    List<Map<String, Object>> batches(@Param("collectorId") Long collectorId, @Param("status") String status);

    Map<String, Object> batch(long id);

    List<Map<String, Object>> items(@Param("id") long id, @Param("status") String status);

    void saveItem(Map<String, Object> item);
}

package com.medkg.busi.collection.mapper;

import com.medkg.busi.collection.registry.CollectorManifest;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/** 采集管理数据访问。所有写入使用平台生成的主键或稳定编码。 */
public interface CollectionMapper {
    List<Map<String, Object>> collectors(
            @Param("keyword")
            String keyword,
            @Param("status")
            String status);

    Map<String, Object> collector(
            @Param("id")
            long id,
            @Param("lock")
            boolean lock);

    List<Map<String, Object>> lockRegistry();

    void saveSource(CollectorManifest.Source source);

    void saveCollector(CollectorManifest manifest);

    void markFile(
            @Param("id")
            long id,
            @Param("state")
            String state,
            @Param("message")
            String message);

    int changeStatus(
            @Param("id")
            long id,
            @Param("status")
            String status);

    int activeCount(long id);

    void createBatch(
            @Param("id")
            long id,
            @Param("number")
            String number,
            @Param("version")
            String version,
            @Param("user")
            String user);

    long batchId(String number);

    int started(
            @Param("id")
            long id,
            @Param("run")
            String run);

    int heartbeat(long id);

    int recover();

    int finish(Map<String, Object> result);

    List<Map<String, Object>> batches(
            @Param("collectorId")
            Long collectorId,
            @Param("status")
            String status);

    Map<String, Object> batch(long id);

    List<Map<String, Object>> items(
            @Param("id")
            long id,
            @Param("status")
            String status);

    void saveItem(Map<String, Object> item);
}

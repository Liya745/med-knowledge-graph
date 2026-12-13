package com.medkg.busi.collection.service;

import com.medkg.busi.collection.mapper.CollectionMapper;
import com.medkg.common.exception.ServiceException;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** 管理数据来源和跨批次原件。 */
@Service
public class CollectionDataService {
    private final CollectionMapper mapper;
    private final RawObjectStore storage;

    public CollectionDataService(CollectionMapper mapper, RawObjectStore storage) {
        this.mapper = mapper;
        this.storage = storage;
    }

    /** 查询已登记来源和关联采集器数。 */
    public List<Map<String, Object>> sources(Map<String, String> filters) {
        return mapper.sources(filters);
    }

    /** 来源停用后关联的采集器不能发起新任务。 */
    public void setSourceStatus(long id, String status) {
        if (!"ENABLED".equals(status) && !"DISABLED".equals(status)) {
            throw new ServiceException("来源状态无效");
        }
        if (mapper.setSourceStatus(id, status) == 0) {
            throw new ServiceException("来源不存在或状态已变更");
        }
    }

    /** 按来源、批次、格式和父记录查询原件。 */
    public List<Map<String, Object>> items(Map<String, String> filters) {
        return mapper.rawItems(filters);
    }

    /** 查询原件来源、存储位置和质量信息。 */
    public Map<String, Object> detail(long id) {
        var item = mapper.rawItem(id);
        if (item == null) {
            throw new ServiceException("原件不存在");
        }
        return item;
    }

    /** 通过原件 ID 查询存储位置，禁止客户端指定任意 OSS 键。 */
    public void download(long id, OutputStream output) throws IOException {
        var item = detail(id);
        if (!"STORED".equals(item.get("itemStatus"))) {
            throw new ServiceException("原件尚未入库");
        }
        storage.download((String) item.get("ossBucket"), (String) item.get("ossObjectKey"), output);
    }
}

package com.medkg.web.controller.collection;

import com.medkg.busi.collection.service.CollectionBatchService;
import com.medkg.common.core.controller.BaseController;
import com.medkg.common.core.domain.AjaxResult;
import com.medkg.common.core.page.TableDataInfo;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 采集批次与原件索引查询。 */
@RestController
@RequestMapping("/collection/batches")
public class CollectionBatchController extends BaseController {
    private final CollectionBatchService batches;

    public CollectionBatchController(CollectionBatchService batches) {
        this.batches = batches;
    }

    /** 按采集器或执行状态查询历史批次。 */
    @PreAuthorize("@ss.hasPermi('collection:batch:list')")
    @GetMapping
    public TableDataInfo list(
            @RequestParam(required = false)
            Long collectorId,
            @RequestParam(required = false)
            String status) {
        startPage();
        return getDataTable(batches.list(collectorId, status));
    }

    /** 查看单个批次的进度和最终统计。 */
    @PreAuthorize("@ss.hasPermi('collection:batch:query')")
    @GetMapping("/{id}")
    public AjaxResult detail(
            @PathVariable
            long id) {
        return success(batches.detail(id));
    }

    /** 分页查看本批次原数据及失败记录。 */
    @PreAuthorize("@ss.hasPermi('collection:item:list')")
    @GetMapping("/{id}/items")
    public TableDataInfo items(
            @PathVariable
            long id,
            @RequestParam(required = false)
            String status) {
        startPage();
        return getDataTable(batches.items(id, status));
    }
}

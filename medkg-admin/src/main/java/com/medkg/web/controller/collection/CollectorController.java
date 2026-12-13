package com.medkg.web.controller.collection;

import com.medkg.busi.collection.service.CollectionBatchService;
import com.medkg.busi.collection.service.CollectorRegistry;
import com.medkg.common.annotation.Log;
import com.medkg.common.core.controller.BaseController;
import com.medkg.common.core.domain.AjaxResult;
import com.medkg.common.core.page.TableDataInfo;
import com.medkg.common.enums.BusinessType;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 数据管理中的采集器注册、启停和手工执行入口。 */
@RestController
@RequestMapping("/collection/collectors")
public class CollectorController extends BaseController {
    private final CollectorRegistry registry;
    private final CollectionBatchService batches;

    public CollectorController(CollectorRegistry registry, CollectionBatchService batches) {
        this.registry = registry;
        this.batches = batches;
    }

    /** 分页查询已登记的采集器。 */
    @PreAuthorize("@ss.hasPermi('collection:collector:list')")
    @GetMapping
    public TableDataInfo list(
            @RequestParam(required = false)
            String keyword,
            @RequestParam(required = false)
            String status) {
        startPage();
        return getDataTable(registry.list(keyword, status));
    }

    /** 查看来源和文件同步详情。 */
    @PreAuthorize("@ss.hasPermi('collection:collector:query')")
    @GetMapping("/{id}")
    public AjaxResult detail(
            @PathVariable
            long id) {
        return success(registry.detail(id));
    }

    /** 重新扫描服务器部署目录。 */
    @Log(title = "同步采集器", businessType = BusinessType.IMPORT)
    @PreAuthorize("@ss.hasPermi('collection:collector:sync')")
    @PostMapping("/sync")
    public AjaxResult sync() {
        return success(registry.sync());
    }

    /** 确认采集器可以运行。 */
    @Log(title = "启用采集器", businessType = BusinessType.UPDATE)
    @PreAuthorize("@ss.hasPermi('collection:collector:edit')")
    @PutMapping("/{id}/enable")
    public AjaxResult enable(
            @PathVariable
            long id) {
        registry.changeStatus(id, true);
        return success();
    }

    /** 禁止后续发起新批次。 */
    @Log(title = "停用采集器", businessType = BusinessType.UPDATE)
    @PreAuthorize("@ss.hasPermi('collection:collector:edit')")
    @PutMapping("/{id}/disable")
    public AjaxResult disable(
            @PathVariable
            long id) {
        registry.changeStatus(id, false);
        return success();
    }

    /** 创建手工采集批次，立即返回批次 ID。 */
    @Log(title = "启动采集器", businessType = BusinessType.INSERT)
    @PreAuthorize("@ss.hasPermi('collection:collector:start')")
    @PostMapping("/{id}/batches")
    public AjaxResult start(
            @PathVariable
            long id) {
        return success(Map.of("batchId", batches.start(id, getUsername())));
    }
}

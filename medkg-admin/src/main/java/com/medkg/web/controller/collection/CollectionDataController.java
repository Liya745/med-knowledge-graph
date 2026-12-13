package com.medkg.web.controller.collection;

import com.medkg.busi.collection.service.CollectionDataService;
import com.medkg.common.annotation.Log;
import com.medkg.common.core.controller.BaseController;
import com.medkg.common.core.domain.AjaxResult;
import com.medkg.common.core.page.TableDataInfo;
import com.medkg.common.enums.BusinessType;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 数据来源和原数据管理接口。 */
@RestController
@RequestMapping("/collection")
public class CollectionDataController extends BaseController {
    private final CollectionDataService service;

    public CollectionDataController(CollectionDataService service) {
        this.service = service;
    }

    /** 分页查询来源。 */
    @PreAuthorize("@ss.hasPermi('collection:source:list')")
    @GetMapping("/sources")
    public TableDataInfo sources(@RequestParam Map<String, String> filters) {
        startPage();
        return getDataTable(service.sources(filters));
    }

    /** 切换整个来源的可用状态。 */
    @PreAuthorize("@ss.hasPermi('collection:source:edit')")
    @Log(title = "数据来源状态", businessType = BusinessType.UPDATE)
    @PutMapping("/sources/{id}/status")
    public AjaxResult status(@PathVariable long id, @RequestParam String status) {
        service.setSourceStatus(id, status);
        return success();
    }

    /** 分页查询所有批次的原件。 */
    @PreAuthorize("@ss.hasPermi('collection:item:list')")
    @GetMapping("/items")
    public TableDataInfo items(@RequestParam Map<String, String> filters) {
        startPage();
        return getDataTable(service.items(filters));
    }

    /** 查看原件及其来源信息。 */
    @PreAuthorize("@ss.hasPermi('collection:item:query')")
    @GetMapping("/items/{id}")
    public AjaxResult detail(@PathVariable long id) {
        return success(service.detail(id));
    }

    /** 以附件方式输出原件，避免浏览器直接执行采集到的 HTML。 */
    @PreAuthorize("@ss.hasPermi('collection:item:download')")
    @PostMapping("/items/{id}/download")
    public void download(@PathVariable long id, HttpServletResponse response) throws IOException {
        response.setHeader("Content-Disposition", "attachment; filename=raw-" + id);
        response.setHeader("X-Content-Type-Options", "nosniff");
        service.download(id, response.getOutputStream());
    }
}

package com.medkg.web.controller.knowledge;

import com.medkg.busi.knowledge.DatasetService;
import com.medkg.busi.knowledge.KnowledgeEditor;
import com.medkg.busi.knowledge.KnowledgeQuery;
import com.medkg.common.annotation.Log;
import com.medkg.common.core.controller.BaseController;
import com.medkg.common.core.domain.AjaxResult;
import com.medkg.common.enums.BusinessType;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** 知识库后台操作。 */
@RestController
@RequestMapping("/knowledge")
public class KnowledgeController extends BaseController {
    private final DatasetService datasets;
    private final KnowledgeQuery query;
    private final KnowledgeEditor editor;

    public KnowledgeController(DatasetService datasets, KnowledgeQuery query, KnowledgeEditor editor) {
        this.datasets = datasets;
        this.query = query;
        this.editor = editor;
    }

    /** 按资源查询分页数据。 */
    @PreAuthorize("@ss.hasPermi('knowledge:read')")
    @GetMapping("/{section}")
    public AjaxResult list(@PathVariable String section, @RequestParam Map<String, String> filters) {
        return success(query.list(section, filters));
    }

    /** 原始记录及来源。 */
    @PreAuthorize("@ss.hasPermi('knowledge:read')")
    @GetMapping("/records/{id}")
    public AjaxResult record(@PathVariable long id) {
        return success(query.record(id));
    }

    /** 实体、属性、别名及关系图。 */
    @PreAuthorize("@ss.hasPermi('knowledge:read')")
    @GetMapping("/entities/{id}")
    public AjaxResult entity(@PathVariable long id) {
        return success(query.entity(id));
    }

    /** 上传 UTF-8 JSONL 原件，使用独立请求体限制。 */
    @PreAuthorize("@ss.hasPermi('knowledge:import')")
    @Log(title = "上传知识数据集", businessType = BusinessType.IMPORT, isSaveRequestData = false)
    @PostMapping(value = "/datasets/upload", consumes = "application/octet-stream")
    public AjaxResult upload(@RequestParam String parser, HttpServletRequest request) throws IOException {
        return success(Map.of("datasetId", datasets.upload(request.getInputStream(), parser)));
    }

    /** 启动导入或重跑同一文件。 */
    @PreAuthorize("@ss.hasPermi('knowledge:import')")
    @Log(title = "导入医学知识", businessType = BusinessType.IMPORT)
    @PostMapping("/datasets/{id}/import")
    public AjaxResult start(@PathVariable long id) {
        datasets.start(id);
        return success();
    }

    /** 从原始记录重新生成缺失的知识。 */
    @PreAuthorize("@ss.hasPermi('knowledge:import')")
    @PostMapping("/records/{id}/retry")
    public AjaxResult retry(@PathVariable long id) {
        datasets.retry(id);
        return success();
    }

    /** 新增或维护类型字典。 */
    @PreAuthorize("@ss.hasPermi('knowledge:types')")
    @Log(title = "知识类型维护", businessType = BusinessType.UPDATE)
    @PostMapping("/types/{section}")
    public AjaxResult type(@PathVariable String section, @RequestBody Map<String, String> form) {
        editor.saveType(section, form);
        return success();
    }

    /** 更新实体、别名、属性和关系。 */
    @PreAuthorize("@ss.hasPermi('knowledge:edit')")
    @Log(title = "医学知识维护", businessType = BusinessType.UPDATE)
    @PostMapping("/{section}/save")
    public AjaxResult save(@PathVariable String section, @RequestBody Map<String, String> form) {
        editor.save(section, form);
        return success();
    }

    /** 记录审核结果。 */
    @PreAuthorize("@ss.hasPermi('knowledge:review')")
    @Log(title = "知识审核", businessType = BusinessType.UPDATE)
    @PutMapping("/{section}/{id}/review")
    public AjaxResult review(@PathVariable String section, @PathVariable long id, @RequestParam boolean approve) {
        editor.review(section, id, approve);
        return success();
    }

    /** 解除人工维护的信息或删除关系。 */
    @PreAuthorize("@ss.hasPermi('knowledge:remove')")
    @Log(title = "删除知识关联", businessType = BusinessType.DELETE)
    @DeleteMapping("/{section}/{id}")
    public AjaxResult remove(@PathVariable String section, @PathVariable long id) {
        editor.remove(section, id);
        return success();
    }

    /** 将重复实体及其关联迁移到目标实体。 */
    @PreAuthorize("@ss.hasPermi('knowledge:edit') and @ss.hasPermi('knowledge:remove')")
    @Log(title = "医学实体合并", businessType = BusinessType.UPDATE)
    @PostMapping("/entities/{id}/merge")
    public AjaxResult merge(@PathVariable long id, @RequestParam long target) {
        editor.merge(id, target);
        return success();
    }
}

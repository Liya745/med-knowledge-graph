package com.medkg.web.controller.collection;

import com.medkg.busi.collection.service.RawDeleteService;
import com.medkg.common.annotation.Log;
import com.medkg.common.core.controller.BaseController;
import com.medkg.common.core.domain.AjaxResult;
import com.medkg.common.enums.BusinessType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** 单条和批量删除共用同一预览、授权和确认流程。 */
@RestController
@RequestMapping("/collection/items")
@PreAuthorize("@ss.hasPermi('collection:item:remove') and @ss.hasPermi('collection:item:list')")
public class RawDeleteController extends BaseController {
    private final RawDeleteService service;

    public RawDeleteController(RawDeleteService service) {
        this.service = service;
    }

    /** 预览选中范围、关联附件和 OSS 引用。 */
    @PostMapping("/delete-preview")
    public AjaxResult preview(@RequestBody RawDeleteService.Selection selection) {
        return success(service.preview(getUserId(), selection));
    }

    /** 仅凭本人的预览编号确认删除。 */
    @Log(title = "删除原数据", businessType = BusinessType.DELETE)
    @PostMapping("/batch-delete")
    public AjaxResult submit(@RequestParam String taskId) {
        return success(service.submit(getUserId(), taskId));
    }

    /** 页面重新打开后可查询最近的删除任务。 */
    @GetMapping("/delete-tasks")
    public AjaxResult history() {
        return success(service.history(getUserId()));
    }

    /** 查询当前进度。 */
    @GetMapping("/delete-tasks/{taskId}")
    public AjaxResult detail(@PathVariable String taskId) {
        return success(service.detail(getUserId(), taskId));
    }

    /** 重试失败的对象清理。 */
    @Log(title = "重试原件清理", businessType = BusinessType.DELETE)
    @PostMapping("/delete-tasks/{taskId}/retry")
    public AjaxResult retry(@PathVariable String taskId) {
        service.retry(getUserId(), taskId);
        return success();
    }
}

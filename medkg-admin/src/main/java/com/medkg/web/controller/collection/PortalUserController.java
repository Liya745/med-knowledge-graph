package com.medkg.web.controller.collection;

import com.medkg.busi.portal.account.PortalUserAdmin;
import com.medkg.common.annotation.Log;
import com.medkg.common.core.domain.AjaxResult;
import com.medkg.common.core.page.TableDataInfo;
import com.medkg.common.enums.BusinessType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/** 仅允许具备相应若依权限的管理员操作前台账号。 */
@RestController
@RequestMapping("/collection/users")
public class PortalUserController {
    private final PortalUserAdmin users;

    /** 注入前台账号管理服务。 */
    public PortalUserController(PortalUserAdmin users) {
        this.users = users;
    }

    /** 分页查询 Web 用户。 */
    @PreAuthorize("@ss.hasPermi('collection:webUser:list')")
    @GetMapping
    public TableDataInfo list(@RequestParam(defaultValue = "") String keyword, @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "1") int pageNum, @RequestParam(defaultValue = "10") int pageSize) {
        return users.list(keyword, status, pageNum, pageSize);
    }

    /** 停用或恢复用户。 */
    @Log(title = "Web 用户状态", businessType = BusinessType.UPDATE)
    @PreAuthorize("@ss.hasPermi('collection:webUser:edit')")
    @PutMapping("/{id}/status")
    public AjaxResult change(@PathVariable long id, @RequestParam boolean enabled) {
        users.change(id, enabled);
        return AjaxResult.success();
    }

    /** 注销后无法恢复。 */
    @Log(title = "注销 Web 用户", businessType = BusinessType.DELETE)
    @PreAuthorize("@ss.hasPermi('collection:webUser:remove')")
    @DeleteMapping("/{id}")
    public AjaxResult remove(@PathVariable long id) {
        users.remove(id);
        return AjaxResult.success();
    }
}

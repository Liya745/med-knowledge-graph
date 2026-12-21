package com.medkg.web.controller.portal;

import com.medkg.busi.portal.PortalGraph;
import com.medkg.common.annotation.Anonymous;
import com.medkg.common.core.domain.AjaxResult;
import org.springframework.web.bind.annotation.*;

/** 用户端只读医学知识查询。 */
@Anonymous
@RestController
@RequestMapping("/portal")
public class PortalController {
    private final PortalGraph graph;

    public PortalController(PortalGraph graph) {
        this.graph = graph;
    }

    /** 获取知识范围和类型。 */
    @GetMapping("/stats")
    public AjaxResult stats() {
        return AjaxResult.success(graph.stats());
    }

    /** 分页检索和输入联想。 */
    @GetMapping("/search")
    public AjaxResult search(@RequestParam(defaultValue = "") String q, @RequestParam(defaultValue = "") String type,
            @RequestParam(defaultValue = "false") boolean exact, @RequestParam(defaultValue = "1") int page) {
        return AjaxResult.success(graph.search(q, type, exact, page));
    }

    /** 查询单一实体、属性和关系。 */
    @GetMapping("/entities/{id}")
    public AjaxResult entity(@PathVariable long id) {
        return AjaxResult.success(graph.detail(id));
    }

    /** 获取两个实体的共同邻居。 */
    @GetMapping("/common")
    public AjaxResult common(@RequestParam long a, @RequestParam long b) {
        return AjaxResult.success(graph.common(a, b));
    }

    /** 获取最大深度内的最短路径。 */
    @GetMapping("/paths")
    public AjaxResult paths(@RequestParam long a, @RequestParam long b, @RequestParam(defaultValue = "3") int depth) {
        return AjaxResult.success(graph.routes(a, b, depth));
    }
}

package com.medkg.busi.collection.runner;

import com.alibaba.fastjson2.JSONObject;
import com.medkg.busi.collection.mapper.CollectionMapper;
import com.medkg.busi.collection.service.RawItemService;
import java.util.HashMap;
import java.util.Map;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 每个批次独立维护事件顺序和实际保存情况。 */
public class BatchProgress {
    private static final Logger LOG = LoggerFactory.getLogger(BatchProgress.class);
    private final CollectionMapper mapper;
    private final RawItemService items;
    private final long id;
    private String runId;
    private int fetched;
    private int itemFailures;
    private int discoveryFailures;
    private int saveFailures;
    private JSONObject summary;
    private String error;

    public BatchProgress(CollectionMapper mapper, RawItemService items, long id) {
        this.mapper = mapper;
        this.items = items;
        this.id = id;
    }

    /** 严格检查事件顺序，只有 started 后的原件才可入库。 */
    public void accept(JSONObject event, byte[] content) {
        String run = event.getString("run_id");
        String type = event.getString("event");
        if (summary != null || run == null || !run.matches("[a-f0-9]{32}")) {
            throw new IllegalStateException("运行编号或事件顺序异常");
        }
        if (runId == null) {
            if (!"started".equals(type) || mapper.started(id, run) != 1) {
                throw new IllegalStateException("批次无法进入运行状态");
            }
            runId = run;
            return;
        }
        if (!runId.equals(run)) {
            throw new IllegalStateException("运行编号发生变化");
        }
        switch (type) {
            case "item" -> store(event, content);
            case "item_error" -> recordFailure(event);
            case "finished" -> summary = event;
            default -> throw new IllegalStateException("未知采集事件");
        }
    }

    private void store(JSONObject event, byte[] content) {
        fetched++;
        try {
            items.store(id, event, content);
        } catch (RuntimeException ex) {
            saveFailures++;
            error = "原件校验或保存失败：" + ex.getClass().getSimpleName();
            LOG.warn("批次 {} 原件处理失败，异常类型 {}", id, ex.getClass().getName());
            items.failed(id, event, error);
        }
    }

    private void recordFailure(JSONObject event) {
        error = event.getString("error");
        if ("discovery".equals(event.getString("stage"))) {
            discoveryFailures++;
            error = "范围发现失败 " + event.getString("origin_url") + " " + error;
        } else {
            itemFailures++;
            items.failed(id, event, error);
        }
    }

    /** 进程退出、遍历汇总及实际交付全部一致，才可由数据库按已存条数判定成功。 */
    public void finish(Integer exitCode, String interruption) {
        Map<String, Object> result = new HashMap<>();
        boolean complete = summary != null && Boolean.TRUE.equals(summary.get("traversal_completed"));
        boolean consistent = summary != null && Integer.valueOf(fetched).equals(summary.getInteger("fetched"))
                && Integer.valueOf(itemFailures).equals(summary.getInteger("item_failures"))
                && Integer.valueOf(discoveryFailures).equals(summary.getInteger("discovery_failures"));
        if (interruption != null) {
            error = interruption;
        } else if (!consistent) {
            error = "进程缺少结束事件或交付计数不一致";
        } else if (error == null && (!complete || !Integer.valueOf(0).equals(exitCode))) {
            error = "采集遍历未完成或进程异常退出";
        }
        if (saveFailures > 0) {
            error = "平台保存失败 " + saveFailures + " 份，最近异常：" + error;
        }
        result.put("id", id);
        result.put("exitCode", exitCode);
        result.put("fetched", fetched);
        result.put("itemFailures", itemFailures);
        result.put("discoveryFailures", discoveryFailures);
        result.put("traversalCompleted", complete);
        if (summary != null) {
            result.put("scopesDiscovered", summary.get("scopes_discovered"));
            result.put("scopesCompleted", summary.get("scopes_completed"));
        }
        result.put("success", consistent && complete && interruption == null && Integer.valueOf(0).equals(exitCode)
                && itemFailures == 0 && discoveryFailures == 0 && saveFailures == 0);
        result.put("error", StringUtils.left(error, 1000));
        mapper.finish(result);
    }
}

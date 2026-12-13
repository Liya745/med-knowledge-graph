# medkg 采集器启动与交付契约

## 注册描述文件规范

每个采集器在 `medkg_collectors/sources/<目录名>/` 下提供非空的 `__main__.py` 和 UTF-8 编码的 `manifest.json`。描述文件上限为 64 KiB。以下是中国疾控中心的示例。

```json
{
  "source": {
    "code": "china_cdc",
    "name": "中国疾病预防控制中心",
    "homepageUrl": "https://www.chinacdc.cn/",
    "termsUrl": null
  },
  "collector": {
    "code": "china_cdc_health",
    "name": "中国疾控中心医学科普采集器",
    "version": "1.0.0",
    "description": "遍历健康科普栏目及官网推荐的科普文章，获取 HTML 和同站附件。"
  }
}
```

| 字段 | 约定 |
| --- | --- |
| 目录名、`source.code`、`collector.code` | 1 至 64 个字符，以小写英文字母开头，其余为小写英文字母、数字或下划线。来源编码标识平台，采集器编码全局唯一且稳定。 |
| `source.name`、`collector.name` | 必填，最多 128 个字符。同一来源下的多份清单应提供一致的来源信息。 |
| `source.homepageUrl`、`source.termsUrl` | HTTPS 地址，最多 2048 个字符。主页必填，许可说明可省略或设为 null。 |
| `collector.version` | 必填，最多 32 个字符。当前首次登记版本为 1.0.0，发布时更新。 |
| `collector.description` | 必填，最多 1000 个字符，说明实际覆盖范围和原件格式。 |

Java 在部署目录读取清单，模块名统一由 `medkg_collectors.sources.` 加目录名得到。可执行代码由部署人员维护。Python 统一入口与各来源启动程序共用清单中的编码。增加来源可参考 [WHO 入口](medkg_collectors/sources/who/__main__.py) 和 [对应清单](medkg_collectors/sources/who/manifest.json)。

首次登记为 `PENDING`，后续同步更新文件信息，保留管理员状态和备注。重复采集器编码、同一来源的元数据冲突或无效文件会在同步响应中列出。已登记目录异常时标记 `INVALID`，移除后标记 `MISSING`。完整恢复并同步后文件状态为 `NORMAL`。启动前会再次核对磁盘上的清单哈希。

## 启动

每个来源提供独立的 Python 模块。使用者直接启动模块，采集器在内部维护入口、内容筛选、分页和文件类型。Java 创建批次后通过子进程环境变量 `MEDKG_BATCH_ID` 传入一个正整数。没有该变量时，采集器以独立运行方式启动。每次启动自动分配唯一 `run_id`。

平台可为每个来源登记一条自动采集入口，并在创建批次时完成入口关联。Python 的标准输入不承载任务配置。

## 交付

标准输出使用 UTF-8 JSONL，每行一个事件。所有事件共同携带 `collector_code`、`run_id` 和 `batch_id`。独立运行时 `batch_id` 为 `null`。

| 事件 | 字段与介绍 |
| --- | --- |
| `started` | `started_at` 为带时区的开始时间。 |
| `item` | `origin_url`、`request_method` 和 `request_params` 标识原始请求；`category` 表示来源内的栏目或范围；`title`、`raw_format`、`fetched_at` 和 `byte_length` 说明原件；`content_sha256` 为原始字节的十六进制 SHA-256；`content_base64` 为原始文件内容。可含 `original_name`、`content_type`、`parent_origin_url`、`record_count` 和 `quality_warning`。 |
| `item_error` | `origin_url`、`category`、`stage` 和 `error` 定位问题。`discovery` 表示列表、栏目或分页未能遍历，`download_or_validation` 表示某份原件获取或校验失败，附带原始请求方法和参数。 |
| `finished` | `finished_at` 为结束时间；`scopes_discovered` 和 `scopes_completed` 统计已识别及完成遍历的范围；`fetched` 表示已交付原件数；`failed` 为 `item_failures` 与 `discovery_failures` 之和；`traversal_completed` 表示本次已识别范围的发现流程是否完成。 |

范围的单位由来源决定，例如疾控的一级栏目、维基的医学分类、CBLUE 的数据集。完成范围遍历和每份原件都获取成功分别统计。报表中的 `fetched` 是采集交付数，实际入库数由 Java 根据 OSS 和 MySQL 保存结果计算。

ZIP 成员继续使用包地址和 `request_params.member` 识别。附属文件可带 `parent_origin_url`，平台可据此关联同批次文章。图片的 `raw_format` 按文件头判断，`content_type` 和原文件名保留来源值。原件内容和记录号保持原样，质量提示可供清洗排查。

进程退出码 0 表示遍历和采集均成功，1 表示采集或发现失败，2 表示启动配置无效。进程中断时，平台根据已收到并保存的原件统计部分结果。

## 存储和重试

平台收到 `item` 后解码并核对原始字节，保存到 OSS、写入 MySQL，两个步骤完成后才确认 `STORED`。同一批次以 `(batch_id, request_hash)` 处理重复交付，`request_hash` 依据请求方法、规范地址与业务参数计算。内容哈希可用于识别内容未变化的原件和复用对象。重新运行会重新发现当前范围的资料，平台根据已存原件和失败记录处理重试。数据表字段见[原始采集表脚本](../sql/20261125/01_create_raw_collection_tables.sql)。

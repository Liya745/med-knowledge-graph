# medkg 采集器启动与交付契约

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

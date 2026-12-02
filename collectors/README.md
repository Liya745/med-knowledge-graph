# medkg 数据采集器

每个采集器维护自己的公开来源和采集范围。启动后自动发现原件并逐件输出。Python 负责获取和校验原始资料，Java 平台负责 OSS 存储、MySQL 登记及跨批次去重。

## 在 PowerShell 中运行

使用本机 Python 3.10 或以上版本。每条命令启动一个采集器，无需填写网址、栏目、数量或批次编号。启动中国疾控中心采集器：

```powershell
Set-Location 'E:\med-knowledge-graph\med-knowledge-graph\collectors'
python -B -m medkg_collectors.sources.china_cdc
```

脚本随采随输出，文章、图片和文件会以 Base64 出现在结果中。手工查看时可以只显示开始、错误和汇总行：

```powershell
python -B -m medkg_collectors.sources.china_cdc |
    Where-Object { $_ -match '"event": "(started|item_error|finished)"' }
```

把命令最后的模块名换成下表中的任意一个，就能启动对应来源。完整输出由接收程序读取，也可以用 PowerShell 将整份 JSONL 输出保存到本地供调试。程序默认输出到终端。

| 模块名 | `collector_code` | 启动后自动采集的范围 |
| --- | --- | --- |
| `china_cdc` | `china_cdc_health` | 官网首页明确推荐的科普内容，以及「健康科普」九个一级栏目及其可发现的子栏目、列表分页、文章、同站附件与媒体。 |
| `who` | `who` | WHO 中文实况报道索引链接的所有专题。 |
| `nhc` | `nhc` | 采集器内置的国家卫健委食养与慢病防治指南 PDF。 |
| `futian` | `futian` | 自动翻查福田区健康教育通知列表，按通知主题发现宣教资料 DOCX。 |
| `fujian` | `fujian` | 疾病分类和手术操作分类国家临床版通知的全部 XLSX 附件。 |
| `wikidata` | `wikidata` | 自动遍历已登记中文医学分类，将条目关联的 Q 实体作为完整 JSON 交付。 |
| `zhwiki` | `zhwiki` | 自动遍历糖尿病、肥胖、高血压、传染病、癌症和疫苗分类的正文成员，交付完整 XML。 |
| `opencmkg` | `opencmkg` | 上游公开的医学三元组、实体词典和人工标注文件，按上游说明用于学术研究。 |
| `cblue` | `cblue` | 实体标注 CMeEE、关系标注 CMeIE、诊断标准化 CHIP-CDN，交付三套数据的 train、dev、test。 |
| `taiwan` | `taiwan` | 保健辟谣 ODS 和糖尿病尿液蛋白质检查率 CSV，通过元数据接口查找实际下载地址。 |

疾控采集范围基于官网导航、页面脚本和可识别的科普链接。孤立页面、第三方嵌入媒体以及超过单件 64 MiB 上限的文件可能无法采集。两个维基采集器使用同一组医学分类，遍历当前分类的正文成员及其分页。文档与数据集来源以表内所列材料范围为准。

## Java 启动与接收

以 `collectors/` 作为进程工作目录，使用来源对应的模块启动 Python。平台创建批次后，在子进程环境变量中设置 `MEDKG_BATCH_ID`，例如 `5001`。本地独立运行自动生成 `run_id`，`batch_id` 为空。

标准输出为 UTF-8 JSONL。程序发出 `started` 后逐件发出 `item` 或 `item_error`，最后发出 `finished`。 Java 从 `content_base64` 解出原始字节，按 `content_sha256` 校验并保存，按来源地址和请求参数登记。字段细节见 [采集器契约](CONTRACT.md)。

扩充来源时，在来源代码里维护公开入口和发现规则。现有来源清单见[数据获取落库步骤](../docs/2026-11-23-数据获取落库步骤.md)。

# medkg 原始资料采集器

这里集中存放 medkg 的 Python 采集器。每个采集器负责从指定来源发现并获取原件，Java 平台统一创建采集批次、保存原件到 OSS，并在 MySQL 登记结果。后续医学实体抽取、关系构建和图谱检索使用这些资料，属于平台后续的业务环节。

## 目录导航

```text
collectors/
├── README.md                   本目录导航与新增采集器的步骤
├── CONTRACT.md                 Python 采集器和 Java 平台的交付约定
├── medkg_collectors/
│   ├── common/                 跨来源复用的 Python 代码，例如平台交付客户端
│   └── sources/                按数据来源分目录
│       ├── china_cdc/          中国疾控中心「健康科普」
│       └── …                   另外九个来源，目录名与下表标识一致
└── tests/                      放采集器测试和小型样本，按来源组织
```

## 十个来源的统一入口

从 `collectors/` 运行 `python -B -m medkg_collectors`，用标准输入传入一份契约 v1 任务。加 `--preview` 会真实下载并校验，仅输出元数据和大小。正式运行会逐件输出带 Base64 原始字节的 JSON 行。Java 后端可以流式逐行读取，完成 OSS 保存和数据库登记。中国疾控中心原有的独立命令也可继续使用。

例如，在 PowerShell 中导出两篇中文医学百科原文。指定 UTF-8 可让中文条目名通过管道完整传入 Python。

```powershell
Set-Location 'E:\med-knowledge-graph\med-knowledge-graph\collectors'
$OutputEncoding = [System.Text.UTF8Encoding]::new($false)
$task = @{
    contract_version = 1
    collector_code = 'zhwiki'
    batch_id = 1
    entry_id = 1
    entry_url = 'https://dumps.wikimedia.org/zhwiki/latest/'
    options = @{ titles = @('糖尿病', '高血压') }
}
$task | ConvertTo-Json -Depth 4 -Compress | python -B -m medkg_collectors --preview
```

将示例中的 `collector_code`、`entry_url` 和 `options` 按下表替换即可切换来源。所有来源都接受正整数 `max_items`，限定本次尝试的不同原件数量。未配置专用选项时可以省略 `options`。

| 采集器标识 | 可填写的实际入口 | 交付内容及范围 |
| --- | --- | --- |
| `china_cdc_health` | [肥胖与代谢性疾病](https://www.chinacdc.cn/jkkp/mxfcrb/fpdx/)、[心血管疾病](https://www.chinacdc.cn/jkkp/mxfcrb/xxg/) 或[肿瘤及癌症](https://www.chinacdc.cn/jkkp/mxfcrb/zlaz/) | 每个任务采集一个栏目的文章 HTML。 |
| `who` | [WHO 中文实况报道索引](https://www.who.int/zh/news-room/fact-sheets) 或[单篇专题](https://www.who.int/zh/news-room/fact-sheets/detail/diabetes) | 索引模式逐篇下载其中链接的中文专题 HTML；专题模式下载一篇。 |
| `nhc` | [卫健委指南问答 PDF](https://www.nhc.gov.cn/wjw/c100378/202301/7faed9993c9b45aea158c5335346f282/files/1732844468167_10535.pdf) | 支持同站 `/wjw/`、`/ylyjs/` 下的发布页及 PDF，另支持 `/cms-search/downFiles/` 的 PDF 直链。 |
| `futian` | [福田健康教育通知](https://www.szft.gov.cn/bmxx_qt/jkjy/tzgg/content/post_10947433.html) | 逐份获取通知链接的 DOCX；也支持该站附件直链。 |
| `fujian` | [福建疾病编码通知](https://wjw.fujian.gov.cn/xxgk/fgwj/zxwj/201904/t20190412_4848943.htm) | 获取发布页的 XLSX 并去除重复链接，也支持本栏目 XLSX 直链。 |
| `wikidata` | [Wikidata 实体](https://www.wikidata.org/wiki/Q12206) | 默认取得入口实体的完整 JSON。可用 `ids` 指定一批 Q 编号，例如 `["Q12206","Q12136"]`。保留全部语言标签与声明。 |
| `zhwiki` | [中文维基条目](https://zh.wikipedia.org/wiki/糖尿病) 或[中文数据包目录](https://dumps.wikimedia.org/zhwiki/latest/) | 使用 MediaWiki 导出接口取得 XML 正文。以数据包目录作为入口时填写 `titles` 或 `category`。 |
| `opencmkg` | [OpenCMKG 仓库](https://github.com/RuiqingDing/OpenCMKG) | 原样交付完整的 `triples.txt`。上游标明仅供学术研究。 |
| `cblue` | [天池数据集](https://tianchi.aliyun.com/dataset/95414/hasRank) 或 [CBLUE 官方仓库](https://github.com/CBLUEbenchmark/CBLUE) | 覆盖 CMeEE 实体标注、CMeIE 关系标注和 CHIP-CDN 诊断名称标准化，核对 [PaddleNLP 公布的包校验值](https://github.com/PaddlePaddle/PaddleNLP/blob/develop/paddlenlp/datasets/cblue.py)。可选 `datasets` 和 `splits`，如 `{"datasets":["CMeIE"],"splits":["dev"]}`。默认交付三套数据的 train、dev、test，共九个原件。 |
| `taiwan` | [保健辟谣](https://data.gov.tw/dataset/43338) 或[糖尿病检查率](https://data.gov.tw/dataset/39209) | 根据已登记数据集 ID 从官方元数据接口发现下载地址，交付 ODS 或 CSV。每个入口单独发起任务。 |

对于通知和数据集发布页，入口页用于发现附件，原件是实际下载的文件。CBLUE 的 `origin_url` 记录压缩包 URL，`request_params.member` 区分同包内的原文件；平台计算请求哈希时需包含这个参数。CMeIE 的文件名以 `.json` 结尾，内容实际为逐行 JSON，交付格式标为 `JSONL`。采集器按文件校验格式，保留原始字节。新增九个采集器每份原件上限为 64 MiB。

**按医学分类发现数据。** 在上面的 PowerShell 示例中将 `options` 换成 `@{ category = '糖尿病'; max_items = 20 }`，即可从中文维基百科分类发现当前层级的正文条目，并按页继续读取。相同选项也适用于 `wikidata`，使用表中对应的 Wikidata 入口，即可取得分类成员关联的 Q 实体。分类模式与手工指定的 `titles` 或 `ids` 互斥。

**读取质量信息。** CSV、三元组和 CBLUE 原件的交付事件带有 `record_count`，表示实际检查的记录总数。OpenCMKG 或 CBLUE 的个别记录存在缺项、标注位置异常时，事件另带 `quality_warning.flagged_records` 和 `example_records`，分别表示可疑记录总数和最多十个示例序号（从 1 开始）。原件完整交付，平台可在后续清洗时定位这些记录。传输不完整、表结构损坏、伪装为正文的错误页等会产生失败事件。

## 运行中国疾控中心采集器

以下示例使用[肥胖与代谢性疾病](https://www.chinacdc.cn/jkkp/mxfcrb/fpdx/index.html)。采集器跟随同栏目的静态分页链接，检查文章标题和正文区域，保留完整 HTML。含图片或视频的页面也可作为 HTML 原件交付。使用 Python 3.10 或更高版本的标准库即可运行。

在 PowerShell 中试采两篇。以下批次 ID 和入口 ID 仅用于本地演示，平台调用时传实际 ID。

```powershell
Set-Location 'E:\med-knowledge-graph\med-knowledge-graph\collectors'
$task = '{"contract_version":1,"collector_code":"china_cdc_health","batch_id":1,"entry_id":1,"entry_url":"https://www.chinacdc.cn/jkkp/mxfcrb/fpdx/","options":{"max_items":2}}'
$task | python -B -m medkg_collectors.sources.china_cdc --preview
```

`--preview` 会真实下载文章，仅输出标题、原文地址、字节数等元数据。去掉该参数即可交付原件。省略 `max_items` 时遍历整个栏目；设置后最多尝试指定数量的不同文章，包含失败的条目。

**平台接入。** 以 `collectors/` 为工作目录启动上述模块，将一份 UTF-8 JSON 任务写入标准输入并关闭输入。逐行读取标准输出的 UTF-8 JSON 事件：

| 事件 | 接收方处理 |
| --- | --- |
| `item` | 将 `content_base64` 解码为原始字节，连同请求信息和元数据交给平台的原件保存服务。 |
| `item_error` | 登记该原文地址和错误原因，其他文章继续采集。 |
| `finished` | 读取 `traversal_completed`、`limit_reached`、`fetched`、`failed` 和 `error`。达到任务指定上限也算完成本次范围。 |

退出码 0 表示指定范围抓取完成且无单件失败，1 表示任务或单件失败，2 表示命令或输入 JSON 无效。进程中断且没有结束事件时按中断处理。启动器及 Java 保存服务需要另外接入；平台应以 OSS 和 MySQL 的保存结果确认 `STORED`。同一批次任务重新执行会再次交付相同原文地址，接收方按契约去重。

## 新增一个来源时怎么做

1. 先看[已整理的数据来源和格式](../docs/2026-11-23-数据获取落库步骤.md)，确认这次要采集的栏目、入口和原件格式。例如，网页正文和网页链接的 PDF 是两份可以分别保存的原件。
2. 在 `medkg_collectors/sources/` 下选择对应来源目录。新来源使用小写英文和下划线命名。同一网站下的多个栏目可以共用一个来源目录，通过任务入口区分。
3. 按[采集器契约](CONTRACT.md)接收任务、获取原件、逐件交付并报告结束。各站点的分页、详情页识别和附件发现逻辑放在各自的来源目录。多个采集器共用的交付逻辑放进 `common/`。
4. 在 `tests/` 下按来源验证正常获取、单件失败及重复交付。样本选用小型、可随仓库共享的资料。批量采集得到的正式原件交给平台保存。

采集器开发者重点阅读契约中的「任务输入」和「逐件交付」。平台开发者还需对照「确认、去重与结束」及[原始采集表建表脚本](../sql/20261125/01_create_raw_collection_tables.sql)实现接收和入库。

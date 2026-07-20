# 中国热舒适数据集 PMV 校准代码模块

## 1. 模块范围

本模块将完整实验迭代归档为四层 Java 包：数据准备、阶段一旧标签联合优化、阶段二受约束联合优化、阶段三最终固定阈值参数优化。所有实验均读取同一份筛选后的个人级 CSV；机器学习仅作性能对照，不纳入当前代码归档。

```text
experiments.china
├── data       数据筛选和热工况识别
├── common     读取样本、重算 PMV、标签与区间评价工具
├── stage1     旧标签下的分工况联合搜索
├── stage2     嵌套舒适/平衡、节能互斥的联合搜索
└── stage3     固定经验区间，只搜索 PMV 参数
```

完整实验动机、历史结果和最终取舍见[PMV 参数优化方法文档](02-pmv-parameter-optimization-methodology.md)。

## 2. 数据准备层

| 类 | 输入 | 输出 | 对应实验步骤 |
|---|---|---|---|
| `data.ChineseRawDatasetPreparer` | 原始 Class I/II/III CSV | 带 `thermal_context` 的统一个人级 CSV | 跳过分组说明、标准化字段、统一筛选和 PMV 有效范围筛选 |
| `data.ChineseDatasetFilter` | 已标准化的中国热舒适 CSV | 带 `thermal_context` 的个人级 CSV | 兼容已有标准化数据的二次筛选入口 |
| `data.ThermalContextClassifier` | 建筑运行方式、HVAC、季节、室外温度等元数据 | `cooling`、`heating`、`free`、`unknown` | 将样本划分为制冷/制热/自然通风工况 |
| `common.ChineseExperimentSupport` | 筛选后的 CSV 或内存样本 | PMV 数组、TSV 标签、候选区间及分类指标 | 三个优化阶段的共享计算层 |

筛选要求 `ta_0_1_c`、`rh_0_1_percent`、`air_velocity_0_1_m_s`、`mean_radiant_temperature_c`、`met`、`clo`、`tsv`、`dataset_pmv` 完整；同时原始 `hvac_mode` 必须能从建筑运行方式明确映射为 `AC` 或 `FR`，并保留 `dataset_pmv ∈ [-3, 3]` 的记录。历史运行结果为 41,977 条原始记录筛选为 33,085 条个人级样本：制冷 8,943、制热 10,709、自然通风 13,433。

完整重跑优先使用 `experiments.ExperimentPipelineMain`，它会自动读取项目内的三份原始 Class 数据并写入 `results/02_chinese_data_preparation/`。`ChineseDatasetFilter` 保留为对已标准化 CSV 的兼容入口。

## 3. 阶段一：旧标签下的混合/分工况联合搜索

对应优化方法文档的“2.3 阶段一”。这一阶段的目标是验证制冷、制热、自然通风不能简单共用一套 PMV 参数和区间。

| 类 | 输入 | 主要输出 | 旧标签口径 |
|---|---|---|---|
| `stage1.ContextSplitJointExperiment` | 筛选后的个人级 CSV | 每个工况的最优 `clo / met / deltaTr / airSpeedScale`、舒适/平衡/节能 PMV 区间和加权 F1 | 舒适 `ABS(TSV)≤0.5`；平衡 `ABS(TSV)≤1.0`；节能与前两者重叠 |

```bash
java -cp target/classes com.spacecomfort.control.experiments.china.stage1.ContextSplitJointExperiment \
  /absolute/path/to/chinese_person_level_filtered.csv
```

代码恢复历史完整候选口径：每个工况使用 3 个手工候选和 4,500 个随机候选，共 4,503 组。旧标签中的节能区间会与舒适、平衡重叠，因此该阶段仅用于解释为什么要分工况，不能直接产出部署区间。

## 4. 阶段二：嵌套舒适/平衡、节能互斥的联合搜索

对应优化方法文档的“2.4 阶段二”。该阶段先解决旧口径的模式重叠问题，再联合搜索参数和 PMV 区间位置。

| 类 | 输入 | 主要输出 | 强制约束 |
|---|---|---|---|
| `stage2.NestedExclusiveJointExperiment` | 筛选后的个人级 CSV | 制冷、制热的最优参数、嵌套/互斥区间和加权 F1 | 平衡区间必须包含舒适区间；节能区间位于正确冷热侧且不与平衡重叠 |

```bash
java -cp target/classes com.spacecomfort.control.experiments.china.stage2.NestedExclusiveJointExperiment \
  /absolute/path/to/chinese_person_level_filtered.csv
```

标签为舒适 `ABS(TSV)≤0.5`、平衡 `ABS(TSV)≤1.0`、制冷节能 `1<TSV≤2`、制热节能 `-2≤TSV<-1`。该阶段能得到结构上合理的分类区间，但历史结果显示舒适区间会为提高 F1 而偏移到 `PMV>0`；此时 PPD 的最低点仍在 `PMV=0`，解释性产生冲突。

## 5. 阶段三：最终固定经验区间参数搜索

对应优化方法文档的“2.5 阶段三”，也是部署接口采用的路线。

| 类 | 输入 | 输出 | 固定 PMV 区间 |
|---|---|---|---|
| `stage3.FixedThresholdParameterSearch` | 筛选后的个人级 CSV | 每个工况的最优参数与舒适/平衡/节能 F1 | 舒适 `[-0.5,0.5]`，平衡 `[-1,1]`，制冷节能 `[1,2]`，制热节能 `[-2,-1]` |

```bash
java -cp target/classes com.spacecomfort.control.experiments.china.stage3.FixedThresholdParameterSearch \
  /absolute/path/to/chinese_person_level_filtered.csv
```

搜索参数是固定有效 `clo`、有效 `met`、`deltaTr` 和风速比例系数。总分为 `0.5 × 舒适 F1 + 0.3 × 平衡 F1 + 0.2 × 节能 F1`，与历史固定经验阈值实验一致。

### 历史完整候选范围

阶段二、阶段三均使用 2 个手工候选加 4,500 个随机候选，即每个制冷/制热工况 4,502 组：

| 待调参数 | 制冷范围 | 制热范围 | 步长或采样方式 |
|---|---|---|---|
| `clo` | 0.30–0.90 | 0.60–1.50 | 0.05 clo 离散步长 |
| `met_eff` | 1.00–1.35 | 1.00–1.35 | 连续均匀随机采样 |
| `delta_tr` | -1.00–1.00 °C | -1.00–1.00 °C | 连续均匀随机采样 |
| `air_speed_scale` | 0.50–1.60 | 0.50–1.60 | 连续均匀随机采样 |

固定随机种子保证 Java 重跑可重复。由于 Java 与历史 Python 的随机数发生器不同，候选序列不是逐项完全一致；但候选数量、手工基准、范围和离散步长保持一致。

## 6. 复现边界

- Java 实现保留了每个阶段的核心标签、参数、区间和指标计算逻辑，并恢复历史阶段一的 4,503 组、阶段二/三的 4,502 组候选口径。
- 环境级敏感性实验和机器学习对照不重复纳入交付包，以免将工程项目变成探索文件合集。
- 若需要逐项复现历史随机候选，应进一步统一 Python/Java 的随机数发生器与原始标准化文件版本。最终部署参数以 `deployment.TunedPmvParameters` 为准。

# 05 机器学习训练模块

## 模块定位

本模块在最终中国个人级数据集上训练 Gradient Boosting 模式分类器，用于与“固定经验 PMV 阈值、只优化 PMV 参数”的最终路线对照。它不是当前空调控制主接口：机器学习可以直接拟合 TSV 标签，但不天然保证温度区间连续、单调或具有 PMV 的物理解释。

## 数据与训练流程

```mermaid
flowchart LR
    A["个人级最终数据\n33,085 条"] --> B{"热工况拆分"}
    B --> C["制冷 8,943 条"]
    B --> D["制热 10,709 条"]
    C --> E["舒适 / 平衡 / 节能\n三个二分类标签"]
    D --> E
    E --> F["分层 75% 训练\n25% 测试，固定种子"]
    F --> G["Gradient Boosting\n100 棵树，深度 3，学习率 0.10"]
    G --> H["测试集 P / R / F1"]
    G --> I["全量拟合上限"]
```

输入为五个数值特征：空气温度 `ta_0_1_c`、相对湿度 `rh_0_1_percent`、空气流速 `air_velocity_0_1_m_s`、服装热阻 `clo`、代谢率 `met`。制冷和制热分别训练，不将工况作为特征编码。

模式标签沿用当前业务口径：舒适 `abs(TSV)<=0.5`；平衡 `abs(TSV)<=1.0`，包含舒适；制冷节能侧 `1<TSV<=2`；制热节能侧 `-2<=TSV<-1`。

## 模型构建

```mermaid
flowchart TD
    A["五维数值输入"] --> B["由正类比例确定初始概率"]
    B --> C["计算逻辑损失残差"]
    C --> D["最大深度 3 的回归树\n按残差平方误差切分"]
    D --> E["Newton 叶节点更新"]
    E --> F{"100 棵树完成？"}
    F -- 否 --> C
    F -- 是 --> G["正类概率 >= 0.5\n得到模式判断"]
```

Java 实现用 32 个分位直方图候选切分点，避免外部运行时依赖。历史实验使用 scikit-learn `GradientBoostingClassifier`；两者都使用 100 棵树、最大深度 3、学习率 0.10，但候选切分和随机拆分实现不同，因此以数据口径、模型规模和性能趋势复现为准，不要求逐位一致。

## 代码与运行

| 类 | 作用 |
|---|---|
| `experiments.ml.BinaryGradientBoosting` | Java 标准库实现的二分类梯度提升树，输入二维特征和 0/1 标签，输出概率或标签。 |
| `experiments.ml.GradientBoostingModeExperiment` | 读取 CSV、构造模式标签、分层拆分、训练模型、计算指标并输出结果。 |
| `experiments.common.ClassificationMetrics` | 复用的 Precision、Recall、F1 计算。 |

```bash
javac --add-modules jdk.httpserver -encoding UTF-8 -d target/classes $(find src/main/java -name '*.java' | sort)
java -cp target/classes com.spacecomfort.control.experiments.ml.GradientBoostingModeExperiment \
  results/02_chinese_data_preparation/chinese_person_level_filtered.csv \
  results/07_machine_learning_gradient_boosting
```

输出 `metrics.csv`（逐模式指标）、`overall_metrics.csv`（加权综合 F1）和 `summary.md`（本次重跑摘要）。

## Java 重跑与历史实验核对

历史参考为 `current_label_gradient_boosting_report.md` 中的 `person_level / gradient_boosting_train_test`，使用相同原始特征、工况、标签和 75%/25% 拆分比例。

| 工况 | 历史 scikit-learn 测试加权 F1 | Java 重跑测试加权 F1 | 差异 |
|---|---:|---:|---:|
| 制冷 | 0.6111 | 0.6176 | +0.0065 |
| 制热 | 0.6226 | 0.6092 | -0.0134 |

差异均在约 0.014 以内，数据、标签、工况和性能趋势均得到复现。制热节能正样本只有 303 条，Java 测试模型没有选出正类；历史实验中该少样本类别同样最不稳定，不能只以综合分数解读。

## 与最终 PMV 路线的对比

PMV 对比对象为模块 02 阶段三，固定经验区间、仅优化 `clo / met / delta_tr / air_speed_scale`。PMV 是全量参数搜索分数，GB 同时报告测试集与全量拟合。

| 工况 | 固定经验阈值 PMV 加权 F1 | GB 测试集加权 F1 | GB 全量拟合 F1 |
|---|---:|---:|---:|
| 制冷 | 0.6172 | 0.6176 | 0.6245 |
| 制热 | 0.5338 | 0.6092 | 0.6270 |

制冷下测试综合分接近，制热下 GB 的样本级分类能力更高；全量拟合只代表训练集拟合上限。

Gradient Boosting 不作为当前温度控制接口主路线，原因是：

1. 固定其他输入枚举温度时，树模型可能给出多个断裂温度段。
2. 温度变化不保证对应模式概率单调，需要额外的单调约束或后处理。
3. 树阈值组合没有 PMV 热平衡公式的物理解释。
4. 线上使用需要保存模型或导出大量树规则，而 PMV 只需要公式和少量校准参数。

因此，机器学习适合作为性能基线、离线分析和后续辅助校准器；需要生成连续、可解释温度段的空调控制仍以优化 PMV 为主。

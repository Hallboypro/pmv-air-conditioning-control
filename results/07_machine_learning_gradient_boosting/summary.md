# Java Gradient Boosting 重跑结果

- 数据：最终个人级中国热舒适数据集，制冷/制热分别训练。
- 特征：空气温度、相对湿度、空气流速、clo、met。
- 模型：每个 `工况 × 模式` 训练一个二分类梯度提升树，100 棵树、最大深度 3、学习率 0.10。
- 划分：固定种子分层 75% 训练、25% 测试；另报告全量拟合结果。
- 标签：舒适 `abs(TSV)<=0.5`，平衡 `abs(TSV)<=1.0`，节能侧制冷 `1<TSV<=2`、制热 `-2<=TSV<-1`。

| 工况 | 模式 | 模型 | Precision | Recall | F1 | 覆盖率 |
|---|---|---|---:|---:|---:|---:|
| cooling | comfort | gradient_boosting_train_test | 0.5782 | 0.6994 | 0.6331 | 0.6118 |
| cooling | comfort | gradient_boosting_full_fit | 0.6107 | 0.7173 | 0.6597 | 0.5942 |
| cooling | balance | gradient_boosting_train_test | 0.8770 | 0.9791 | 0.9252 | 0.9307 |
| cooling | balance | gradient_boosting_full_fit | 0.8727 | 0.9793 | 0.9230 | 0.9355 |
| cooling | energy | gradient_boosting_train_test | 1.0000 | 0.0625 | 0.1176 | 0.0022 |
| cooling | energy | gradient_boosting_full_fit | 0.8824 | 0.0469 | 0.0890 | 0.0019 |
| heating | comfort | gradient_boosting_train_test | 0.6227 | 0.7138 | 0.6651 | 0.6117 |
| heating | comfort | gradient_boosting_full_fit | 0.6348 | 0.7601 | 0.6918 | 0.6389 |
| heating | balance | gradient_boosting_train_test | 0.8584 | 0.9956 | 0.9220 | 0.9918 |
| heating | balance | gradient_boosting_full_fit | 0.8618 | 0.9956 | 0.9239 | 0.9880 |
| heating | energy | gradient_boosting_train_test | 0.0000 | 0.0000 | 0.0000 | 0.0000 |
| heating | energy | gradient_boosting_full_fit | 1.0000 | 0.0099 | 0.0196 | 0.0003 |

## 加权综合 F1

| 工况 | 模型 | 加权 F1 |
|---|---|---:|
| cooling | gradient_boosting_train_test | 0.6176 |
| cooling | gradient_boosting_full_fit | 0.6245 |
| heating | gradient_boosting_train_test | 0.6092 |
| heating | gradient_boosting_full_fit | 0.6270 |

该实现使用 Java 标准库自实现的直方图切分梯度提升树；与历史 scikit-learn 的树分裂和随机切分实现不同，因此不承诺逐位相同，而以特征、标签、工况、模型规模和性能趋势复现为准。

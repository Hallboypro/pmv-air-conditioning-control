# PMV 空调温度控制交付包

这是一个 Java 17 / Maven 项目，包含 PMV 预实验、中国热舒适数据校准、可部署控制接口、本地可视化网站和机器学习性能对照。项目只使用 Java 标准库，没有运行时第三方依赖。

## 模块

| 目录/包 | 内容 |
|---|---|
| `docs/01-ashrae-db2-pre-experiment.md` | ASHRAE Global Thermal Comfort Database II 预实验结论与局限性 |
| `experiments.ashrae` | 关键的 PMV-TSV 相关性预实验入口 |
| `docs/02-chinese-calibration-module.md` | 中国热舒适数据筛选与 PMV 参数优化说明 |
| `experiments.china.data` | 中国数据筛选与热工况识别 |
| `experiments.china.stage1` | 旧标签下的分工况参数/区间联合搜索 |
| `experiments.china.stage2` | 嵌套舒适/平衡、节能互斥的受约束联合搜索 |
| `experiments.china.stage3` | 最终固定经验区间下的 PMV 参数搜索 |
| `deployment` | 空调系统可调用的 PMV 温度控制接口 |
| `web` | 纯 Java 本地控制网站，展示控制结果与温度段 |
| `docs/03-air-conditioner-control-guide.md` | 控制流程与接口说明 |
| `docs/04-control-website.md` | 网站作用与启动说明 |
| `docs/05-machine-learning-module.md` | Gradient Boosting 训练、Java 重跑与最终 PMV 路线对比 |
| `experiments.ml` | Gradient Boosting 二分类训练与实验结果写入 |
| `datasets/` | 项目内归档的 ASHRAE DB II 与中国热舒适原始数据 |
| `results/` | 一键重跑后按数据整理和实验阶段归档的结果 |

## 编译与运行

有 Maven 时：

```bash
mvn package
java --add-modules jdk.httpserver -cp target/classes com.spacecomfort.control.web.ControlWebServer
```

当前机器没有 Maven 时，可以仅用 JDK 17：

```bash
mkdir -p target/classes
javac --release 17 --add-modules jdk.httpserver -d target/classes $(find src/main/java -name '*.java')
java --add-modules jdk.httpserver -cp target/classes com.spacecomfort.control.web.ControlWebServer
```

启动后在浏览器打开 `http://localhost:8093/`。

## 一键重跑实验

项目内已包含两套原始数据。编译后，在项目根目录运行：

```bash
java --add-modules jdk.httpserver -cp target/classes \
  com.spacecomfort.control.experiments.ExperimentPipelineMain
```

该入口依次运行 ASHRAE DB II PMV-TSV 预实验、中国 Class I/II/III 原始数据整理、阶段一旧标签分工况搜索、阶段二嵌套/互斥区间搜索、阶段三固定经验阈值参数搜索和 Gradient Boosting 性能对照。所有新结果写入 `results/`，历史报告不会被覆盖。

## 设计边界

- 最终控制路线是“制冷/制热分工况 + 固定经验 PMV 区间 + PMV 参数校准”。
- 自然通风数据用于分析，不进入当前空调设定温度控制参数。
- 机器学习实验已作为第五模块纳入交付包；它保留为 PMV 的性能对照，不是当前控制核心。

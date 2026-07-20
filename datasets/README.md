# 原始数据集

本目录保存可直接用于项目实验流水线的两套原始数据，避免实验入口依赖项目外的绝对路径。

| 目录 | 文件 | 用途 |
|---|---|---|
| `ashrae-db2/` | `ashrae_db2.01.csv` | ASHRAE Global Thermal Comfort Database II 的 PMV-TSV 预实验 |
| `chinese-thermal-comfort/` | Chinese Thermal Comfort Dataset Class I/II/III | 中国 PMV 校准的原始输入 |

中国数据集每份 CSV 的第一行是字段分组说明，第二行是真实表头；数据准备代码会自动跳过分组说明，并固定取第一组重复测量字段（0.1 m 高度）。

数据仅用于本项目的本地研究、复现实验和结果核验。使用或对外分发前应遵循各数据集的原始许可与引用要求。

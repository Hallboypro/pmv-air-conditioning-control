# 中国数据集整理结果

标准化个人级 CSV：`chinese_person_level_filtered.csv`。

| 阶段 | 样本数 |
|---|---:|
| raw_rows | 41977 |
| complete_pmv_inputs_and_tsv | 34415 |
| explicit_ac_or_fr_hvac_context | 34397 |
| dataset_pmv_in_minus3_to_3 | 33085 |
| unknown_context | 0 |
| retained_person_level | 33085 |
| context_heating | 10709 |
| context_free | 13433 |
| context_cooling | 8943 |

原始 Class I/II/III 数据固定取第一个重复测量高度（0.1 m），保留 PMV 输入、TSV 完整且数据集 PMV 位于 [-3, 3] 的记录；随后按建筑运行方式、HVAC、季节和室外温度推断热工况。

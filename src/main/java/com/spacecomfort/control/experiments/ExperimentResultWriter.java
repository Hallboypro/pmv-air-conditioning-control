package com.spacecomfort.control.experiments;

import com.spacecomfort.control.experiments.ashrae.AshraeDb2PreExperiment;
import com.spacecomfort.control.experiments.china.common.ChineseExperimentSupport.Interval;
import com.spacecomfort.control.experiments.china.common.ChineseExperimentSupport.Parameters;
import com.spacecomfort.control.experiments.china.data.ChineseRawDatasetPreparer.PreparationSummary;
import com.spacecomfort.control.experiments.common.ClassificationMetrics;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 将数据准备和优化阶段的结果统一写为 CSV 与 Markdown。 */
public final class ExperimentResultWriter {
    private ExperimentResultWriter() {
    }

    /** 写入 ASHRAE PMV-TSV 预实验结果。 */
    public static void writeAshrae(Path directory, AshraeDb2PreExperiment.Summary summary) throws IOException {
        Files.createDirectories(directory);
        writeCsv(directory.resolve("metrics.csv"), List.of("metric", "value"), List.of(
                row("metric", "usable_sample_count", "value", String.valueOf(summary.sampleCount())),
                row("metric", "dataset_pmv_tsv_pearson", "value", format(summary.pearson()))));
        writeMarkdown(directory.resolve("summary.md"), "# ASHRAE DB II PMV-TSV 预实验\n\n"
                + "| 指标 | 重跑结果 |\n|---|---:|\n"
                + "| 可用样本数 | " + summary.sampleCount() + " |\n"
                + "| 数据集 PMV 与 Thermal sensation 的 Pearson r | " + format(summary.pearson()) + " |\n\n"
                + "该最小预实验直接使用原始数据库的 `PMV` 和 `Thermal sensation` 字段。"
                + "它用于验证跨地区数据上直接连续拟合 TSV 的局限性，不用于生成中国空调控制参数。\n");
    }

    /** 写入中国原始数据整理的筛选数量与工况分布。 */
    public static void writePreparation(Path directory, PreparationSummary summary, Path outputCsv) throws IOException {
        Files.createDirectories(directory);
        List<Map<String, String>> rows = new ArrayList<>();
        rows.add(row("stage", "raw_rows", "count", String.valueOf(summary.rawRows())));
        rows.add(row("stage", "complete_pmv_inputs_and_tsv", "count", String.valueOf(summary.completeRows())));
        rows.add(row("stage", "explicit_ac_or_fr_hvac_context", "count", String.valueOf(summary.explicitHvacRows())));
        rows.add(row("stage", "dataset_pmv_in_minus3_to_3", "count", String.valueOf(summary.pmvInRangeRows())));
        rows.add(row("stage", "unknown_context", "count", String.valueOf(summary.unknownContextRows())));
        rows.add(row("stage", "retained_person_level", "count", String.valueOf(summary.retainedRows())));
        for (Map.Entry<String, Integer> item : summary.contextCounts().entrySet()) {
            rows.add(row("stage", "context_" + item.getKey(), "count", String.valueOf(item.getValue())));
        }
        writeCsv(directory.resolve("counts.csv"), List.of("stage", "count"), rows);
        StringBuilder markdown = new StringBuilder("# 中国数据集整理结果\n\n")
                .append("标准化个人级 CSV：`").append(outputCsv.getFileName()).append("`。\n\n")
                .append("| 阶段 | 样本数 |\n|---|---:|\n");
        for (Map<String, String> row : rows) {
            markdown.append("| ").append(row.get("stage")).append(" | ").append(row.get("count")).append(" |\n");
        }
        markdown.append("\n原始 Class I/II/III 数据固定取第一个重复测量高度（0.1 m），保留 PMV 输入、TSV 完整且数据集 PMV 位于 [-3, 3] 的记录；随后按建筑运行方式、HVAC、季节和室外温度推断热工况。\n");
        writeMarkdown(directory.resolve("summary.md"), markdown.toString());
    }

    /** 写入一个优化阶段的参数、区间和逐模式分类指标。 */
    public static void writeStage(Path directory, String title, List<StageResult> results, String note) throws IOException {
        Files.createDirectories(directory);
        List<Map<String, String>> rows = new ArrayList<>();
        for (StageResult result : results) {
            addMetricRows(rows, result, "comfort", result.comfort());
            addMetricRows(rows, result, "balance", result.balance());
            addMetricRows(rows, result, "energy", result.energy());
        }
        List<String> headers = List.of("context", "sample_count", "weighted_score", "clo", "met", "delta_tr_c",
                "air_speed_scale", "mode", "pmv_low", "pmv_high", "precision", "recall", "f1", "tp", "fp", "fn");
        writeCsv(directory.resolve("metrics.csv"), headers, rows);
        StringBuilder markdown = new StringBuilder("# ").append(title).append("\n\n");
        if (!note.isBlank()) {
            markdown.append(note).append("\n\n");
        }
        markdown.append("| 工况 | 样本数 | 参数 clo/met/deltaTr/风速系数 | 模式 | PMV 区间 | Precision | Recall | F1 |\n")
                .append("|---|---:|---|---|---|---:|---:|---:|\n");
        for (Map<String, String> row : rows) {
            markdown.append("| ").append(row.get("context")).append(" | ").append(row.get("sample_count"))
                    .append(" | ").append(row.get("clo")).append(" / ").append(row.get("met")).append(" / ")
                    .append(row.get("delta_tr_c")).append(" / ").append(row.get("air_speed_scale"))
                    .append(" | ").append(row.get("mode")).append(" | [").append(row.get("pmv_low"))
                    .append(", ").append(row.get("pmv_high")).append("] | ").append(row.get("precision"))
                    .append(" | ").append(row.get("recall")).append(" | ").append(row.get("f1")).append(" |\n");
        }
        writeMarkdown(directory.resolve("summary.md"), markdown.toString());
    }

    /** 写入重跑结果与历史报告的对比边界。 */
    public static void writeReproducibility(Path directory, PreparationSummary preparation, List<StageResult> stage3) throws IOException {
        Files.createDirectories(directory);
        StringBuilder markdown = new StringBuilder("# 重跑复现性检查\n\n")
                .append("本次使用项目内归档的原始数据、统一 Java 数据准备代码和历史完整候选口径重新运行。\n\n")
                .append("## 数据整理核对\n\n")
                .append("| 指标 | 历史归档 | 本次重跑 | 差异 |\n|---|---:|---:|---:|\n")
                .append("| 原始 Class I/II/III 总行数 | 41,977 | ").append(preparation.rawRows()).append(" | ")
                .append(preparation.rawRows() - 41977).append(" |\n")
                .append("| 最终个人级样本 | 33,085 | ").append(preparation.retainedRows()).append(" | ")
                .append(preparation.retainedRows() - 33085).append(" |\n")
                .append("| 制冷工况 | 8,943 | ").append(preparation.contextCounts().getOrDefault("cooling", 0)).append(" | ")
                .append(preparation.contextCounts().getOrDefault("cooling", 0) - 8943).append(" |\n")
                .append("| 制热工况 | 10,709 | ").append(preparation.contextCounts().getOrDefault("heating", 0)).append(" | ")
                .append(preparation.contextCounts().getOrDefault("heating", 0) - 10709).append(" |\n")
                .append("| 自然通风工况 | 13,433 | ").append(preparation.contextCounts().getOrDefault("free", 0)).append(" | ")
                .append(preparation.contextCounts().getOrDefault("free", 0) - 13433).append(" |\n\n")
                .append("""
                        原始总行数与最终个人级样本数均应严格一致。筛选口径固定为：六项 PMV 输入与 TSV 完整、\
                        原始 `hvac_mode` 明确为 AC 或 FR、数据集 PMV 位于 [-3, 3]，最后再识别制冷/制热/自然通风工况。\
                        不使用季节或室外温度补齐缺失的 HVAC 标注。
                        
                        """)
                .append("## 可严格核验的项目\n\n")
                .append("- 中国数据整理的全部数量和工况分布写入 `02_chinese_data_preparation/counts.csv`。\n")
                .append("- 每一阶段输出的参数、PMV 区间和 Precision/Recall/F1 写入各自 `metrics.csv`。\n")
                .append("- ASHRAE 原始 PMV-TSV Pearson 相关性写入 `01_ashrae_db2_pre_experiment/metrics.csv`。\n\n")
                .append("## 与历史报告的数值差异\n\n")
                .append("历史最终阶段每个工况使用 4,502 组候选参数，得到制冷 `clo=0.35, met=1.3306, deltaTr=-0.9544, 风速系数=0.5767`，制热 `clo=0.90, met=1.3310, deltaTr=-0.9521, 风速系数=1.5954`。\n\n")
                .append("""
                        本交付包已恢复历史候选数量、参数范围、clo 离散步长和手工候选口径：阶段三每个工况均搜索 4,502 组。\
                        Java 与历史 Python 的伪随机数发生器实现不同，因此随机候选序列不承诺逐项相同。\
                        因此应以“相同搜索空间、样本筛选、工况拆分、阶段约束和指标趋势可复现”为验收标准，再将参数末位差异定位到随机序列或数据边界。\
                        阶段三 `weighted_score` 为 0.5 × 舒适 F1 + 0.3 × 平衡 F1 + 0.2 × 节能 F1，与历史综合 F1 口径一致。
                        
                        """)
                .append("| 本次阶段三工况 | 本次加权分数 | 本次参数 clo/met/deltaTr/风速系数 |\n|---|---:|---|\n");
        for (StageResult result : stage3) {
            markdown.append("| ").append(result.context()).append(" | ").append(format(result.weightedScore())).append(" | ")
                    .append(format(result.parameters().clo())).append(" / ").append(format(result.parameters().met()))
                    .append(" / ").append(format(result.parameters().deltaTrC())).append(" / ")
                    .append(format(result.parameters().airSpeedScale())).append(" |\n");
        }
        writeMarkdown(directory.resolve("reproducibility_report.md"), markdown.toString());
    }

    private static void addMetricRows(List<Map<String, String>> rows, StageResult result, String mode, Interval interval) {
        ClassificationMetrics metrics = interval.metrics();
        rows.add(row("context", result.context(), "sample_count", String.valueOf(result.sampleCount()),
                "weighted_score", format(result.weightedScore()), "clo", format(result.parameters().clo()),
                "met", format(result.parameters().met()), "delta_tr_c", format(result.parameters().deltaTrC()),
                "air_speed_scale", format(result.parameters().airSpeedScale()), "mode", mode,
                "pmv_low", format(interval.low()), "pmv_high", format(interval.high()),
                "precision", format(metrics.precision()), "recall", format(metrics.recall()), "f1", format(metrics.f1()),
                "tp", String.valueOf(metrics.truePositive()), "fp", String.valueOf(metrics.falsePositive()),
                "fn", String.valueOf(metrics.falseNegative())));
    }

    private static Map<String, String> row(String... values) {
        Map<String, String> row = new LinkedHashMap<>();
        for (int index = 0; index < values.length; index += 2) {
            row.put(values[index], values[index + 1]);
        }
        return row;
    }

    private static void writeCsv(Path path, List<String> headers, List<Map<String, String>> rows) throws IOException {
        com.spacecomfort.control.experiments.common.SimpleCsv.write(path, headers, rows);
    }

    private static void writeMarkdown(Path path, String content) throws IOException {
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.4f", value);
    }

    /** 统一表达一个优化阶段中某一工况的结果。 */
    public record StageResult(String context, int sampleCount, Parameters parameters, Interval comfort,
                              Interval balance, Interval energy, double weightedScore) {
    }
}

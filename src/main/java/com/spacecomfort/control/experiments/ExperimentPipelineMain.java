package com.spacecomfort.control.experiments;

import com.spacecomfort.control.experiments.ashrae.AshraeDb2PreExperiment;
import com.spacecomfort.control.experiments.china.common.ChineseExperimentSupport;
import com.spacecomfort.control.experiments.china.common.HistoricalCandidateGenerator;
import com.spacecomfort.control.experiments.china.data.ChineseRawDatasetPreparer;
import com.spacecomfort.control.experiments.china.data.ChineseRawDatasetPreparer.PreparationSummary;
import com.spacecomfort.control.experiments.china.stage1.ContextSplitJointExperiment;
import com.spacecomfort.control.experiments.china.stage2.NestedExclusiveJointExperiment;
import com.spacecomfort.control.experiments.china.stage3.FixedThresholdParameterSearch;
import com.spacecomfort.control.experiments.ml.GradientBoostingModeExperiment;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 从项目内原始数据开始，顺序运行 ASHRAE 预实验、中国数据整理及三个 PMV 优化阶段。
 *
 * <p>默认以项目根目录为工作目录，原始数据位于 `datasets/`，结果写入 `results/`。
 * 该入口不会覆盖历史分析文档；每次运行都会刷新本项目自己的结果归档。</p>
 */
public final class ExperimentPipelineMain {
    private ExperimentPipelineMain() {
    }

    /**
     * 运行全部可复现实验。
     *
     * @param args 可选的项目根目录；省略时使用当前工作目录
     * @throws Exception 原始数据不存在、数据处理或结果写入失败时抛出
     */
    public static void main(String[] args) throws Exception {
        Path root = args.length == 0 ? Path.of(".").toAbsolutePath().normalize()
                : Path.of(args[0]).toAbsolutePath().normalize();
        Path datasets = root.resolve("datasets");
        Path results = root.resolve("results");
        Path ashrae = datasets.resolve("ashrae-db2/ashrae_db2.01.csv");
        List<Path> chineseSources = List.of(
                datasets.resolve("chinese-thermal-comfort/Chinese Thermal Comfort Dataset Class I.csv"),
                datasets.resolve("chinese-thermal-comfort/Chinese Thermal Comfort Dataset Class II.csv"),
                datasets.resolve("chinese-thermal-comfort/Chinese Thermal Comfort Dataset Class III.csv"));
        verifyInputs(ashrae, chineseSources);
        Files.createDirectories(results);

        System.out.println("[1/6] 运行 ASHRAE DB II 预实验");
        AshraeDb2PreExperiment.Summary ashraeSummary = AshraeDb2PreExperiment.analyze(ashrae);
        ExperimentResultWriter.writeAshrae(results.resolve("01_ashrae_db2_pre_experiment"), ashraeSummary);

        System.out.println("[2/6] 整理中国热舒适原始数据");
        Path prepared = results.resolve("02_chinese_data_preparation/chinese_person_level_filtered.csv");
        PreparationSummary preparation = ChineseRawDatasetPreparer.prepare(chineseSources, prepared);
        ExperimentResultWriter.writePreparation(results.resolve("02_chinese_data_preparation"), preparation, prepared);

        System.out.println("[3/6] 运行阶段一：旧标签分工况联合优化");
        List<ExperimentResultWriter.StageResult> stage1 = stage1(prepared);
        ExperimentResultWriter.writeStage(results.resolve("03_stage1_context_split"), "阶段一：旧标签分工况联合优化", stage1,
                """
                        旧节能标签与舒适/平衡标签存在重叠。本阶段用于验证混合工况与分工况的差异，不作为部署参数来源。
                        
                        ### 历史搜索口径
                        
                        制冷、制热、自然通风均为 3 个手工候选加 4,500 个随机候选，即每工况 4,503 组。\
                        制冷 clo 为 0.30 到 0.90、制热为 0.60 到 1.50、自然通风为 0.40 到 1.20，离散步长均为 0.05 clo；\
                        met_eff、delta_tr、air_speed_scale 的随机范围分别为 1.00 到 1.35、负 1 到正 1 摄氏度、0.50 到 1.60。""");

        System.out.println("[4/6] 运行阶段二：嵌套/互斥联合优化");
        List<ExperimentResultWriter.StageResult> stage2 = stage2(prepared);
        ExperimentResultWriter.writeStage(results.resolve("04_stage2_nested_exclusive"), "阶段二：嵌套平衡与互斥节能联合优化", stage2,
                "平衡区间强制包含舒适区间；节能区间位于正确冷热侧且不与平衡区间重叠。\n\n"
                        + "### 历史搜索口径\n\n" + HistoricalCandidateGenerator.searchSpaceMarkdown("阶段二固定种子", 2));

        System.out.println("[5/6] 运行阶段三：固定经验阈值参数优化");
        List<ExperimentResultWriter.StageResult> stage3 = stage3(prepared);
        ExperimentResultWriter.writeStage(results.resolve("05_stage3_fixed_threshold"), "阶段三：固定经验阈值参数优化", stage3,
                "固定舒适 [-0.5, 0.5]、平衡 [-1, 1]、制冷节能 [1, 2]、制热节能 [-2, -1]；"
                        + "目标分为 0.5 × 舒适 F1 + 0.3 × 平衡 F1 + 0.2 × 节能 F1。\n\n"
                        + "### 历史搜索口径\n\n" + HistoricalCandidateGenerator.searchSpaceMarkdown("阶段三固定种子", 2));
        ExperimentResultWriter.writeReproducibility(results.resolve("06_reproducibility"), preparation, stage3);
        System.out.println("[6/6] 运行 Gradient Boosting 模式分类对照");
        GradientBoostingModeExperiment.run(prepared, results.resolve("07_machine_learning_gradient_boosting"));
        writeResultReadme(results);
        System.out.println("完成。结果已写入: " + results);
    }

    private static List<ExperimentResultWriter.StageResult> stage1(Path data) throws Exception {
        List<ExperimentResultWriter.StageResult> results = new ArrayList<>();
        ContextSplitJointExperiment.SearchResult mixed = ContextSplitJointExperiment.searchMixed(
                ChineseExperimentSupport.readSamples(data, null));
        results.add(convert(mixed));
        for (String context : List.of("cooling", "heating", "free")) {
            results.add(convert(ContextSplitJointExperiment.search(ChineseExperimentSupport.readSamples(data, context), context)));
        }
        return results;
    }

    private static List<ExperimentResultWriter.StageResult> stage2(Path data) throws Exception {
        List<ExperimentResultWriter.StageResult> results = new ArrayList<>();
        for (String context : List.of("cooling", "heating")) {
            results.add(convert(NestedExclusiveJointExperiment.search(
                    ChineseExperimentSupport.readSamples(data, context), context)));
        }
        return results;
    }

    private static List<ExperimentResultWriter.StageResult> stage3(Path data) throws Exception {
        List<ExperimentResultWriter.StageResult> results = new ArrayList<>();
        List<java.util.Map<String, String>> rows = com.spacecomfort.control.experiments.common.SimpleCsv.read(data);
        for (String context : List.of("cooling", "heating")) {
            List<FixedThresholdParameterSearch.Sample> samples = FixedThresholdParameterSearch.samplesForContext(rows, context);
            FixedThresholdParameterSearch.SearchResult result = FixedThresholdParameterSearch.search(
                    samples, context);
            results.add(new ExperimentResultWriter.StageResult(context,
                    samples.size(),
                    new ChineseExperimentSupport.Parameters(result.clo(), result.met(), result.deltaTr(), result.airSpeedScale()),
                    interval(-0.5, 0.5, result.comfort()), interval(-1.0, 1.0, result.balance()),
                    context.equals("cooling") ? interval(1.0, 2.0, result.energy()) : interval(-2.0, -1.0, result.energy()),
                    result.weightedScore()));
        }
        return results;
    }

    private static ChineseExperimentSupport.Interval interval(double low, double high,
                                                                com.spacecomfort.control.experiments.common.ClassificationMetrics metrics) {
        return new ChineseExperimentSupport.Interval(low, high, metrics);
    }

    private static ExperimentResultWriter.StageResult convert(ContextSplitJointExperiment.SearchResult result) {
        return new ExperimentResultWriter.StageResult(result.context(), result.sampleCount(), result.parameters(),
                result.comfort(), result.balance(), result.energy(), result.weightedF1());
    }

    private static ExperimentResultWriter.StageResult convert(NestedExclusiveJointExperiment.SearchResult result) {
        return new ExperimentResultWriter.StageResult(result.context(), result.sampleCount(), result.parameters(),
                result.comfort(), result.balance(), result.energy(), result.weightedF1());
    }

    private static void verifyInputs(Path ashrae, List<Path> chineseSources) {
        if (!Files.isRegularFile(ashrae)) {
            throw new IllegalArgumentException("缺少 ASHRAE 原始数据: " + ashrae);
        }
        for (Path path : chineseSources) {
            if (!Files.isRegularFile(path)) {
                throw new IllegalArgumentException("缺少中国热舒适原始数据: " + path);
            }
        }
    }

    private static void writeResultReadme(Path results) throws Exception {
        Files.writeString(results.resolve("README.md"), """
                        # 重跑结果目录
                        
                        | 目录 | 内容 |
                        |---|---|
                        | `01_ashrae_db2_pre_experiment` | 全球数据集原始 PMV-TSV 预实验 |
                        | `02_chinese_data_preparation` | 中国三份原始 CSV 的标准化筛选结果和工况分布 |
                        | `03_stage1_context_split` | 旧标签下的混合/分工况联合搜索 |
                        | `04_stage2_nested_exclusive` | 嵌套舒适/平衡、互斥节能的联合搜索 |
                        | `05_stage3_fixed_threshold` | 最终固定经验阈值下的参数搜索 |
                        | `06_reproducibility` | 与历史完整网格实验的复现范围和差异说明 |
                        | `07_machine_learning_gradient_boosting` | Java Gradient Boosting 个人级模式分类重跑结果 |
                        """,
                java.nio.charset.StandardCharsets.UTF_8);
    }
}

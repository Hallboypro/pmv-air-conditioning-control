package com.spacecomfort.control.experiments.ml;

import com.spacecomfort.control.experiments.common.ClassificationMetrics;
import com.spacecomfort.control.experiments.common.SimpleCsv;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * 第五模块：在最终个人级中国热舒适数据集上训练并评估 Gradient Boosting 模式分类器。
 *
 * <p>制冷与制热分别训练；舒适、平衡、节能各训练一个二分类模型。特征为温度、湿度、风速、
 * clo、met。训练/测试版本采用固定种子、分层 75%/25% 划分，另输出全量拟合上限。</p>
 */
public final class GradientBoostingModeExperiment {
    private static final List<String> CONTEXTS = List.of("cooling", "heating");
    private static final List<String> MODES = List.of("comfort", "balance", "energy");
    private static final int TREE_COUNT = 100;
    private static final int MAX_DEPTH = 3;
    private static final double LEARNING_RATE = 0.10;
    private static final long RANDOM_SEED = 42L;

    private GradientBoostingModeExperiment() {
    }

    /**
     * @param args 第一个参数为个人级筛选 CSV，第二个参数为结果目录
     * @throws Exception CSV 无法读取或结果无法写入时抛出
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("用法: GradientBoostingModeExperiment <person-level.csv> <result-dir>");
            return;
        }
        run(Path.of(args[0]), Path.of(args[1]));
    }

    /**
     * 执行完整训练并写入逐模式指标、加权综合指标和说明文档。
     *
     * @param dataPath 中国个人级最终数据集
     * @param outputDirectory 第五模块的结果目录
     * @return 各工况、模型、模式的评估结果
     */
    public static List<Result> run(Path dataPath, Path outputDirectory) throws Exception {
        List<Sample> all = load(dataPath);
        List<Result> results = new ArrayList<>();
        for (String context : CONTEXTS) {
            List<Sample> samples = all.stream().filter(sample -> context.equals(sample.context())).toList();
            for (String mode : MODES) {
                int[] labels = labels(samples, context, mode);
                if (positiveCount(labels) == 0 || positiveCount(labels) == labels.length) continue;
                Split split = stratifiedSplit(samples, labels, RANDOM_SEED + context.hashCode() + mode.hashCode());
                BinaryGradientBoosting trainTest = train(split.trainSamples(), split.trainLabels());
                results.add(evaluate(context, mode, "gradient_boosting_train_test", samples.size(), positiveCount(labels),
                        split.testLabels(), predict(trainTest, split.testSamples())));
                BinaryGradientBoosting full = train(samples, labels);
                results.add(evaluate(context, mode, "gradient_boosting_full_fit", samples.size(), positiveCount(labels), labels,
                        predict(full, samples)));
            }
        }
        write(outputDirectory, results);
        return results;
    }

    /** 从标准化个人级 CSV 中读取五项模型输入与 TSV。 */
    private static List<Sample> load(Path dataPath) throws Exception {
        List<Sample> samples = new ArrayList<>();
        for (Map<String, String> row : SimpleCsv.read(dataPath)) {
            Double ta = SimpleCsv.doubleValue(row, "ta_0_1_c");
            Double rh = SimpleCsv.doubleValue(row, "rh_0_1_percent");
            Double velocity = SimpleCsv.doubleValue(row, "air_velocity_0_1_m_s");
            Double clo = SimpleCsv.doubleValue(row, "clo");
            Double met = SimpleCsv.doubleValue(row, "met");
            Double tsv = SimpleCsv.doubleValue(row, "tsv");
            String context = row.getOrDefault("thermal_context", "");
            if (ta != null && rh != null && velocity != null && clo != null && met != null && tsv != null
                    && CONTEXTS.contains(context)) {
                samples.add(new Sample(context, tsv, new double[] {ta, rh, velocity, clo, met}));
            }
        }
        return samples;
    }

    /** 根据最终业务口径生成二分类模式标签。 */
    private static int[] labels(List<Sample> samples, String context, String mode) {
        int[] result = new int[samples.size()];
        for (int index = 0; index < samples.size(); index++) {
            double tsv = samples.get(index).tsv();
            boolean positive = switch (mode) {
                case "comfort" -> Math.abs(tsv) <= 0.5;
                case "balance" -> Math.abs(tsv) <= 1.0;
                case "energy" -> context.equals("cooling") ? tsv > 1.0 && tsv <= 2.0 : tsv >= -2.0 && tsv < -1.0;
                default -> throw new IllegalArgumentException("未知模式: " + mode);
            };
            result[index] = positive ? 1 : 0;
        }
        return result;
    }

    /** 固定种子分层切分，测试集约占每一类样本的 25%。 */
    private static Split stratifiedSplit(List<Sample> samples, int[] labels, long seed) {
        List<Integer> positive = new ArrayList<>();
        List<Integer> negative = new ArrayList<>();
        for (int index = 0; index < labels.length; index++) (labels[index] == 1 ? positive : negative).add(index);
        Random random = new Random(seed);
        Collections.shuffle(positive, random);
        Collections.shuffle(negative, random);
        boolean[] test = new boolean[labels.length];
        markTest(test, positive);
        markTest(test, negative);
        List<Sample> trainSamples = new ArrayList<>();
        List<Sample> testSamples = new ArrayList<>();
        List<Integer> trainLabels = new ArrayList<>();
        List<Integer> testLabels = new ArrayList<>();
        for (int index = 0; index < labels.length; index++) {
            if (test[index]) {
                testSamples.add(samples.get(index));
                testLabels.add(labels[index]);
            } else {
                trainSamples.add(samples.get(index));
                trainLabels.add(labels[index]);
            }
        }
        return new Split(trainSamples, toArray(trainLabels), testSamples, toArray(testLabels));
    }

    private static void markTest(boolean[] test, List<Integer> indexes) {
        int testCount = Math.max(1, (int) Math.ceil(indexes.size() * 0.25));
        for (int index = 0; index < testCount; index++) test[indexes.get(index)] = true;
    }

    private static BinaryGradientBoosting train(List<Sample> samples, int[] labels) {
        double[][] features = new double[samples.size()][];
        for (int index = 0; index < samples.size(); index++) features[index] = samples.get(index).features();
        BinaryGradientBoosting model = new BinaryGradientBoosting(TREE_COUNT, MAX_DEPTH, LEARNING_RATE);
        model.fit(features, labels);
        return model;
    }

    private static boolean[] predict(BinaryGradientBoosting model, List<Sample> samples) {
        boolean[] predictions = new boolean[samples.size()];
        for (int index = 0; index < samples.size(); index++) predictions[index] = model.predict(samples.get(index).features());
        return predictions;
    }

    private static Result evaluate(String context, String mode, String model, int total, int positive, int[] actual, boolean[] predicted) {
        boolean[] truth = new boolean[actual.length];
        int selected = 0;
        for (int index = 0; index < actual.length; index++) {
            truth[index] = actual[index] == 1;
            if (predicted[index]) selected++;
        }
        ClassificationMetrics metric = ClassificationMetrics.calculate(truth, predicted);
        return new Result(context, mode, model, total, positive, actual.length, selected, metric);
    }

    private static void write(Path directory, List<Result> results) throws Exception {
        Files.createDirectories(directory);
        List<Map<String, String>> rows = new ArrayList<>();
        for (Result result : results) rows.add(toRow(result));
        SimpleCsv.write(directory.resolve("metrics.csv"), List.of("context", "mode", "model", "full_sample_count",
                "positive_count", "evaluation_sample_count", "selected_count", "coverage", "precision", "recall", "f1"), rows);
        List<Map<String, String>> overall = new ArrayList<>();
        for (String context : CONTEXTS) for (String model : List.of("gradient_boosting_train_test", "gradient_boosting_full_fit")) {
            double score = 0.0;
            for (Result result : results) if (result.context().equals(context) && result.model().equals(model)) {
                score += weight(result.mode()) * result.metrics().f1();
            }
            overall.add(row("context", context, "model", model, "weighted_f1", format(score)));
        }
        SimpleCsv.write(directory.resolve("overall_metrics.csv"), List.of("context", "model", "weighted_f1"), overall);
        Files.writeString(directory.resolve("summary.md"), summary(results, overall), StandardCharsets.UTF_8);
    }

    private static String summary(List<Result> results, List<Map<String, String>> overall) {
        StringBuilder text = new StringBuilder("# Java Gradient Boosting 重跑结果\n\n")
                .append("- 数据：最终个人级中国热舒适数据集，制冷/制热分别训练。\n")
                .append("- 特征：空气温度、相对湿度、空气流速、clo、met。\n")
                .append("- 模型：每个 `工况 × 模式` 训练一个二分类梯度提升树，100 棵树、最大深度 3、学习率 0.10。\n")
                .append("- 划分：固定种子分层 75% 训练、25% 测试；另报告全量拟合结果。\n")
                .append("- 标签：舒适 `abs(TSV)<=0.5`，平衡 `abs(TSV)<=1.0`，节能侧制冷 `1<TSV<=2`、制热 `-2<=TSV<-1`。\n\n")
                .append("| 工况 | 模式 | 模型 | Precision | Recall | F1 | 覆盖率 |\n|---|---|---|---:|---:|---:|---:|\n");
        for (Result result : results) {
            text.append("| ").append(result.context()).append(" | ").append(result.mode()).append(" | ")
                    .append(result.model()).append(" | ").append(format(result.metrics().precision())).append(" | ")
                    .append(format(result.metrics().recall())).append(" | ").append(format(result.metrics().f1())).append(" | ")
                    .append(format((double) result.selectedCount() / result.evaluationSampleCount())).append(" |\n");
        }
        text.append("\n## 加权综合 F1\n\n| 工况 | 模型 | 加权 F1 |\n|---|---|---:|\n");
        for (Map<String, String> item : overall) text.append("| ").append(item.get("context")).append(" | ")
                .append(item.get("model")).append(" | ").append(item.get("weighted_f1")).append(" |\n");
        text.append("\n该实现使用 Java 标准库自实现的直方图切分梯度提升树；与历史 scikit-learn 的树分裂和随机切分实现不同，"
                + "因此不承诺逐位相同，而以特征、标签、工况、模型规模和性能趋势复现为准。\n");
        return text.toString();
    }

    private static Map<String, String> toRow(Result result) {
        return row("context", result.context(), "mode", result.mode(), "model", result.model(),
                "full_sample_count", String.valueOf(result.fullSampleCount()), "positive_count", String.valueOf(result.positiveCount()),
                "evaluation_sample_count", String.valueOf(result.evaluationSampleCount()), "selected_count", String.valueOf(result.selectedCount()),
                "coverage", format((double) result.selectedCount() / result.evaluationSampleCount()),
                "precision", format(result.metrics().precision()), "recall", format(result.metrics().recall()), "f1", format(result.metrics().f1()));
    }

    private static Map<String, String> row(String... values) {
        Map<String, String> result = new LinkedHashMap<>();
        for (int index = 0; index < values.length; index += 2) result.put(values[index], values[index + 1]);
        return result;
    }

    private static int positiveCount(int[] values) { int count = 0; for (int value : values) count += value; return count; }
    private static int[] toArray(List<Integer> values) { return values.stream().mapToInt(Integer::intValue).toArray(); }
    private static double weight(String mode) { return switch (mode) { case "comfort" -> .5; case "balance" -> .3; case "energy" -> .2; default -> 0.0; }; }
    private static String format(double value) { return String.format(Locale.ROOT, "%.4f", value); }

    /** 一条训练样本，五个特征顺序固定为 ta/rh/airSpeed/clo/met。 */
    private record Sample(String context, double tsv, double[] features) { }
    /** 分层训练/测试拆分。 */
    private record Split(List<Sample> trainSamples, int[] trainLabels, List<Sample> testSamples, int[] testLabels) { }
    /** 单个模式模型的评估输出。 */
    public record Result(String context, String mode, String model, int fullSampleCount, int positiveCount,
                         int evaluationSampleCount, int selectedCount, ClassificationMetrics metrics) { }
}

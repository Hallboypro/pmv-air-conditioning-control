package com.spacecomfort.control.experiments.ashrae;

import com.spacecomfort.control.experiments.common.SimpleCsv;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * ASHRAE DB II 的最小可复现预实验。
 *
 * <p>输出数据集 PMV 与热感觉投票的 Pearson 相关性。这是诊断性基线，不是生产参数
 * 校准流程，因为数据混合了多个国家、建筑类型和文化/气候背景。</p>
 */
public final class AshraeDb2PreExperiment {
    private AshraeDb2PreExperiment() {
    }

    /**
     * 执行 PMV 与 TSV 的相关性诊断。
     *
     * @param args 唯一参数为 ASHRAE DB II CSV 路径；需要 `pmv` 和 `thermal_sensation` 字段
     * @throws Exception 输入无法读取时抛出
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("用法: AshraeDb2PreExperiment <ashrae-db2.csv>");
            return;
        }
        Summary summary = analyze(Path.of(args[0]));
        System.out.printf("ASHRAE DB II 可用样本数: %d%n", summary.sampleCount());
        System.out.printf("数据集 PMV 与 Thermal sensation 的 Pearson r: %.4f%n", summary.pearson());
        System.out.println("解释：该结果仅用于多地区预实验，不应直接迁移为面向中国人群的控制参数。");
    }

    /**
     * 计算 ASHRAE 数据集自带 PMV 与 Thermal sensation 的 Pearson 相关性。
     *
     * @param path ASHRAE DB II 原始 CSV 路径
     * @return 可用样本量和相关系数
     * @throws Exception CSV 无法读取时抛出
     */
    public static Summary analyze(Path path) throws Exception {
        List<Map<String, String>> rows = SimpleCsv.read(path);
        RunningCorrelation correlation = new RunningCorrelation();
        for (Map<String, String> row : rows) {
            Double pmv = firstNumber(row, "pmv", "PMV");
            Double sensation = firstNumber(row, "thermal_sensation", "thermal sensation", "Thermal sensation",
                    "thermal_sensation_vote");
            if (pmv != null && sensation != null) {
                correlation.add(pmv, sensation);
            }
        }
        return new Summary(correlation.count(), correlation.pearson());
    }

    /** ASHRAE PMV-TSV 预实验的汇总指标。 */
    public record Summary(long sampleCount, double pearson) {
    }

    private static Double firstNumber(Map<String, String> row, String... fields) {
        for (String field : fields) {
            Double value = SimpleCsv.doubleValue(row, field);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    /** 在线累积 Pearson 相关性，避免额外保存数值数组。 */
    private static final class RunningCorrelation {
        private long count;
        private double sumX;
        private double sumY;
        private double sumXX;
        private double sumYY;
        private double sumXY;

        void add(double x, double y) {
            count++;
            sumX += x;
            sumY += y;
            sumXX += x * x;
            sumYY += y * y;
            sumXY += x * y;
        }

        long count() {
            return count;
        }

        double pearson() {
            double numerator = count * sumXY - sumX * sumY;
            double denominator = Math.sqrt((count * sumXX - sumX * sumX) * (count * sumYY - sumY * sumY));
            return denominator == 0.0 ? Double.NaN : numerator / denominator;
        }
    }
}

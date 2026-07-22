package com.spacecomfort.control.experiments.china.common;

import com.spacecomfort.control.core.PmvCalculator;
import com.spacecomfort.control.core.OccupantParameters;
import com.spacecomfort.control.core.ThermalEnvironment;
import com.spacecomfort.control.experiments.common.ClassificationMetrics;
import com.spacecomfort.control.experiments.common.SimpleCsv;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 中国 PMV 分阶段实验共用的数据读取、PMV 重算和区间评价工具。
 * 该类只处理个人级数据，所有阶段均以同一份筛选后的 CSV 为输入。
 */
public final class ChineseExperimentSupport {
    private static final PmvCalculator CALCULATOR = new PmvCalculator();

    private ChineseExperimentSupport() {
    }

    /**
     * 从筛选后 CSV 读取指定工况的完整个人级样本。
     *
     * @param path 带有 thermal_context 字段的 CSV 文件
     * @param context 工况名称，可为 cooling、heating 或 free；传入 null 表示全部样本
     * @return 可计算 PMV 的样本列表
     * @throws IOException CSV 文件无法读取时抛出
     */
    public static List<Sample> readSamples(Path path, String context) throws IOException {
        List<Sample> samples = new ArrayList<>();
        for (Map<String, String> row : SimpleCsv.read(path)) {
            if (context != null && !context.equalsIgnoreCase(row.getOrDefault("thermal_context", ""))) {
                continue;
            }
            Double ta = SimpleCsv.doubleValue(row, "ta_0_1_c");
            Double rh = SimpleCsv.doubleValue(row, "rh_0_1_percent");
            Double velocity = SimpleCsv.doubleValue(row, "air_velocity_0_1_m_s");
            Double tsv = SimpleCsv.doubleValue(row, "tsv");
            if (ta != null && rh != null && velocity != null && tsv != null) {
                samples.add(new Sample(ta, rh, velocity, tsv, row.getOrDefault("thermal_context", "")));
            }
        }
        return samples;
    }

    /**
     * 用一组工程化参数重算全部样本的 PMV。
     *
     * @param samples 输入样本
     * @param parameters 待评价的 clo、met、辐射温度偏移和风速比例系数
     * @return 与 samples 顺序一致的 PMV 数组
     */
    public static double[] pmvValues(List<Sample> samples, Parameters parameters) {
        double[] values = new double[samples.size()];
        OccupantParameters occupant = new OccupantParameters(parameters.met, parameters.clo);
        for (int index = 0; index < samples.size(); index++) {
            Sample sample = samples.get(index);
            double effectiveSpeed = clamp(sample.airSpeedMps * parameters.airSpeedScale, 0.02, 0.80);
            ThermalEnvironment environment = new ThermalEnvironment(
                    sample.airTemperatureC,
                    sample.airTemperatureC + parameters.deltaTrC,
                    effectiveSpeed,
                    sample.relativeHumidityPercent);
            values[index] = CALCULATOR.calculate(environment, occupant).pmv();
        }
        return values;
    }

    /**
     * 在 PMV 网格上搜索符合约束、F1 最高的单一区间。
     *
     * @param pmvs 已计算的 PMV
     * @param target 是否属于该模式真实 TSV 标签
     * @param spec 搜索边界、最大宽度和必须包含的区间约束
     * @return 满足约束且 F1 最高的区间及指标
     */
    public static Interval bestInterval(double[] pmvs, boolean[] target, IntervalSearchSpec spec) {
        double minimum = spec.minimum();
        double maximum = spec.maximum();
        double maxWidth = spec.maxWidth();
        Double mustContainLow = spec.mustContainLow();
        Double mustContainHigh = spec.mustContainHigh();
        if (pmvs.length != target.length || minimum > maximum) {
            throw new IllegalArgumentException("PMV、标签长度不一致或区间搜索边界无效");
        }
        int gridSize = (int) Math.round((maximum - minimum) * 10.0) + 1;
        int[] totalBuckets = new int[gridSize];
        int[] targetBuckets = new int[gridSize];
        int targetCount = 0;
        for (int index = 0; index < pmvs.length; index++) {
            if (target[index]) {
                targetCount++;
            }
            if (pmvs[index] < minimum || pmvs[index] > maximum) {
                continue;
            }
            int bucket = (int) Math.round((pmvs[index] - minimum) * 10.0);
            bucket = Math.max(0, Math.min(gridSize - 1, bucket));
            totalBuckets[bucket]++;
            if (target[index]) {
                targetBuckets[bucket]++;
            }
        }
        int[] totalPrefix = prefix(totalBuckets);
        int[] targetPrefix = prefix(targetBuckets);
        Interval best = null;
        for (int lowIndex = 0; lowIndex < gridSize; lowIndex++) {
            double low = roundTenth(minimum + lowIndex * 0.1);
            for (int highIndex = lowIndex; highIndex < gridSize; highIndex++) {
                double high = roundTenth(minimum + highIndex / 10.0);
                if (high - low > maxWidth + 1e-9
                        || (mustContainLow != null && low > mustContainLow)
                        || (mustContainHigh != null && high < mustContainHigh)) {
                    continue;
                }
                int selected = totalPrefix[highIndex + 1] - totalPrefix[lowIndex];
                int truePositive = targetPrefix[highIndex + 1] - targetPrefix[lowIndex];
                int falsePositive = selected - truePositive;
                int falseNegative = targetCount - truePositive;
                double precision = selected == 0 ? 0.0 : (double) truePositive / selected;
                double recall = targetCount == 0 ? 0.0 : (double) truePositive / targetCount;
                double f1 = precision + recall == 0.0 ? 0.0 : 2.0 * precision * recall / (precision + recall);
                ClassificationMetrics metrics = new ClassificationMetrics(precision, recall, f1,
                        truePositive, falsePositive, falseNegative);
                Interval candidate = new Interval(low, high, metrics);
                if (best == null || candidate.metrics.f1() > best.metrics.f1()) {
                    best = candidate;
                }
            }
        }
        if (best == null) {
            throw new IllegalStateException("没有找到满足约束的 PMV 区间");
        }
        return best;
    }

    /** 根据 TSV、模式和标签口径构造二分类真值。 */
    public static boolean[] labels(List<Sample> samples, String context, Mode mode, LabelScheme scheme) {
        boolean[] values = new boolean[samples.size()];
        for (int index = 0; index < samples.size(); index++) {
            double tsv = samples.get(index).tsv;
            values[index] = switch (scheme) {
                case OLD_OVERLAPPING -> oldLabel(tsv, context, mode);
                case NESTED_EXCLUSIVE -> nestedExclusiveLabel(tsv, context, mode);
            };
        }
        return values;
    }

    /** 返回小型候选参数集，既适合本地复现实验，也覆盖最终方案附近的参数。 */
    public static List<Parameters> compactCandidates(String context) {
        double[] clos = context.equals("heating") ? new double[]{0.70, 0.90, 1.10, 1.30} : new double[]{0.35, 0.50, 0.70, 0.90};
        double[] mets = {1.20, 1.30, 1.3306};
        double[] offsets = {-0.95, -0.50, 0.00, 0.50};
        double[] speedScales = context.equals("heating") ? new double[]{0.80, 1.20, 1.60} : new double[]{0.55, 0.80, 1.00};
        List<Parameters> candidates = new ArrayList<>();
        for (double clo : clos) {
            for (double met : mets) {
                for (double offset : offsets) {
                    for (double speedScale : speedScales) {
                        candidates.add(new Parameters(clo, met, offset, speedScale));
                    }
                }
            }
        }
        return candidates;
    }

    private static boolean oldLabel(double tsv, String context, Mode mode) {
        return switch (mode) {
            case COMFORT -> Math.abs(tsv) <= 0.5;
            case BALANCE -> Math.abs(tsv) <= 1.0;
            case ENERGY -> context.equals("cooling") ? tsv >= 0.0 && tsv <= 1.5
                    : context.equals("heating") ? tsv >= -1.5 && tsv <= 0.0 : Math.abs(tsv) <= 1.5;
        };
    }

    private static boolean nestedExclusiveLabel(double tsv, String context, Mode mode) {
        return switch (mode) {
            case COMFORT -> Math.abs(tsv) <= 0.5;
            case BALANCE -> Math.abs(tsv) <= 1.0;
            case ENERGY -> context.equals("cooling") ? tsv > 1.0 && tsv <= 2.0 : tsv >= -2.0 && tsv < -1.0;
        };
    }

    private static double clamp(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    /** 将整数桶计数转换为前缀和，支持 O(1) 区间计数。 */
    private static int[] prefix(int[] values) {
        int[] result = new int[values.length + 1];
        for (int index = 0; index < values.length; index++) {
            result[index + 1] = result[index] + values[index];
        }
        return result;
    }

    private static double roundTenth(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    /** PMV 实验使用的三种业务模式。 */
    public enum Mode { COMFORT, BALANCE, ENERGY }

    /** 阶段一旧标签与阶段二/三嵌套互斥标签两种口径。 */
    public enum LabelScheme { OLD_OVERLAPPING, NESTED_EXCLUSIVE }

    /** 一条具备空气温度、湿度、风速和 TSV 的个人级样本。 */
    public record Sample(double airTemperatureC, double relativeHumidityPercent, double airSpeedMps, double tsv,
                         String context) {
    }

    /** 一组待搜索或待评价的工程化 PMV 参数。 */
    public record Parameters(double clo, double met, double deltaTrC, double airSpeedScale) {
    }

    /** PMV 区间及其分类指标。 */
    public record Interval(double low, double high, ClassificationMetrics metrics) {
    }

    /**
     * PMV 区间搜索的范围与结构约束。
     *
     * @param minimum 下界最小搜索值
     * @param maximum 上界最大搜索值
     * @param maxWidth 最大允许区间宽度
     * @param mustContainLow 若不为 null，候选区间必须覆盖该下界
     * @param mustContainHigh 若不为 null，候选区间必须覆盖该上界
     */
    public record IntervalSearchSpec(
            double minimum,
            double maximum,
            double maxWidth,
            Double mustContainLow,
            Double mustContainHigh) {
    }
}

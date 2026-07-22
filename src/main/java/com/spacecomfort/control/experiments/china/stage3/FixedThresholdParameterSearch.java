package com.spacecomfort.control.experiments.china.stage3;

import com.spacecomfort.control.core.PmvCalculator;
import com.spacecomfort.control.core.OccupantParameters;
import com.spacecomfort.control.core.ThermalEnvironment;
import com.spacecomfort.control.experiments.common.ClassificationMetrics;
import com.spacecomfort.control.experiments.china.common.ChineseExperimentSupport.Parameters;
import com.spacecomfort.control.experiments.china.common.HistoricalCandidateGenerator;
import com.spacecomfort.control.experiments.china.data.ChineseDatasetFilter;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static com.spacecomfort.control.experiments.common.SimpleCsv.doubleValue;
import static com.spacecomfort.control.experiments.common.SimpleCsv.read;

/**
 * 阶段三最终实验：固定经验 PMV 区间，仅搜索 PMV 计算参数。
 * 这样可以保持 PMV=0 为 PPD 最低点，避免为了提高标签 F1 而平移舒适区间。
 *
 * <p>输入为 {@link ChineseDatasetFilter} 的输出。制冷、制热分别搜索；总分以舒适
 * 舒适、平衡、节能 F1 分别按 0.5、0.3、0.2 加权。节能侧样本较少，因此需结合单项指标谨慎解读。</p>
 */
public final class FixedThresholdParameterSearch {
    private static final PmvCalculator CALCULATOR = new PmvCalculator();

    private FixedThresholdParameterSearch() {
    }

    /**
     * 对制冷、制热两种工况分别执行固定阈值参数搜索。
     *
     * @param args 唯一参数为筛选后的个人级 CSV 路径
     * @throws Exception 输入文件无法读取时抛出
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("用法: FixedThresholdParameterSearch <filtered-person-level.csv>");
            return;
        }
        List<Map<String, String>> rows = read(Path.of(args[0]));
        for (String context : List.of("cooling", "heating")) {
            List<Sample> samples = samplesForContext(rows, context);
            SearchResult result = search(samples, context);
            System.out.printf("%n%s 工况样本: %d%n%s%n", context, samples.size(), result.describe());
        }
    }

    /**
     * 在一个工况内搜索历史完整候选集。
     *
     * @param samples 单一工况的完整样本
     * @param context `cooling` 或 `heating`
     * @return 舒适/平衡加权 F1 最高的候选参数及全部模式指标
     */
    public static SearchResult search(List<Sample> samples, String context) {
        if (samples.isEmpty()) {
            throw new IllegalArgumentException("工况没有样本: " + context);
        }
        SearchResult best = null;
        for (Parameters parameters : HistoricalCandidateGenerator.stageThree(context)) {
            SearchResult candidate = evaluate(samples, context, parameters.clo(), parameters.met(),
                    parameters.deltaTrC(), parameters.airSpeedScale());
            if (best == null || candidate.weightedScore() > best.weightedScore()) {
                best = candidate;
            }
        }
        return best;
    }

    private static SearchResult evaluate(List<Sample> samples, String context, double clo, double met,
                                         double trOffset, double speedScale) {
        boolean[] comfortActual = new boolean[samples.size()];
        boolean[] comfortPredicted = new boolean[samples.size()];
        boolean[] balanceActual = new boolean[samples.size()];
        boolean[] balancePredicted = new boolean[samples.size()];
        boolean[] energyActual = new boolean[samples.size()];
        boolean[] energyPredicted = new boolean[samples.size()];
        OccupantParameters occupant = new OccupantParameters(met, clo);
        for (int index = 0; index < samples.size(); index++) {
            Sample sample = samples.get(index);
            double effectiveSpeed = clamp(sample.airSpeedMps * speedScale, 0.02, 0.80);
            ThermalEnvironment environment = new ThermalEnvironment(
                    sample.airTemperatureC,
                    sample.airTemperatureC + trOffset,
                    effectiveSpeed,
                    sample.relativeHumidityPercent);
            double pmv = CALCULATOR.calculate(environment, occupant).pmv();
            comfortActual[index] = Math.abs(sample.tsv) <= 0.5;
            comfortPredicted[index] = Math.abs(pmv) <= 0.5;
            balanceActual[index] = Math.abs(sample.tsv) <= 1.0;
            balancePredicted[index] = Math.abs(pmv) <= 1.0;
            energyActual[index] = context.equals("cooling") ? sample.tsv > 1.0 && sample.tsv <= 2.0
                    : sample.tsv >= -2.0 && sample.tsv < -1.0;
            energyPredicted[index] = context.equals("cooling") ? pmv >= 1.0 && pmv <= 2.0
                    : pmv >= -2.0 && pmv <= -1.0;
        }
        ClassificationMetrics comfort = ClassificationMetrics.calculate(comfortActual, comfortPredicted);
        ClassificationMetrics balance = ClassificationMetrics.calculate(balanceActual, balancePredicted);
        ClassificationMetrics energy = ClassificationMetrics.calculate(energyActual, energyPredicted);
        return new SearchResult(clo, met, trOffset, speedScale, comfort, balance, energy,
                0.5 * comfort.f1() + 0.3 * balance.f1() + 0.2 * energy.f1());
    }

    /**
     * 从统一个人级记录中提取指定工况的 PMV 输入样本。
     *
     * @param rows 筛选后的统一 CSV 行记录
     * @param context cooling 或 heating
     * @return 具备空气温度、湿度、风速和 TSV 的样本
     */
    public static List<Sample> samplesForContext(List<Map<String, String>> rows, String context) {
        List<Sample> samples = new ArrayList<>();
        for (Map<String, String> row : rows) {
            if (!context.equalsIgnoreCase(row.getOrDefault("thermal_context", ""))) {
                continue;
            }
            Double ta = doubleValue(row, "ta_0_1_c");
            Double rh = doubleValue(row, "rh_0_1_percent");
            Double velocity = doubleValue(row, "air_velocity_0_1_m_s");
            Double tsv = doubleValue(row, "tsv");
            if (ta != null && rh != null && velocity != null && tsv != null) {
                samples.add(new Sample(ta, rh, velocity, tsv));
            }
        }
        return samples;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    /** 一条可用于 PMV 重算的个人级记录。 */
    public record Sample(double airTemperatureC, double relativeHumidityPercent, double airSpeedMps, double tsv) {
    }

    /** 最优候选参数以及各模式分类结果。 */
    public record SearchResult(double clo, double met, double deltaTr, double airSpeedScale,
                               ClassificationMetrics comfort, ClassificationMetrics balance,
                               ClassificationMetrics energy, double weightedScore) {
        /** @return 便于在命令行阅读的参数与指标摘要。 */
        public String describe() {
            return "clo=" + clo + ", met=" + met + ", deltaTr=" + deltaTr + ", airSpeedScale=" + airSpeedScale
                    + String.format("%nweightedScore=%.4f, comfortF1=%.4f, balanceF1=%.4f, energyF1=%.4f",
                    weightedScore, comfort.f1(), balance.f1(), energy.f1());
        }
    }
}

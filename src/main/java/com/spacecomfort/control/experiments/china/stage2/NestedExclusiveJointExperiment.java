package com.spacecomfort.control.experiments.china.stage2;

import com.spacecomfort.control.experiments.china.common.ChineseExperimentSupport;
import com.spacecomfort.control.experiments.china.common.ChineseExperimentSupport.Interval;
import com.spacecomfort.control.experiments.china.common.ChineseExperimentSupport.LabelScheme;
import com.spacecomfort.control.experiments.china.common.ChineseExperimentSupport.Mode;
import com.spacecomfort.control.experiments.china.common.ChineseExperimentSupport.Parameters;
import com.spacecomfort.control.experiments.china.common.ChineseExperimentSupport.Sample;
import com.spacecomfort.control.experiments.china.common.HistoricalCandidateGenerator;

import java.nio.file.Path;
import java.util.List;

/**
 * 阶段二复现实验：使用“平衡包含舒适、节能互斥”的 TSV 标签，联合搜索 PMV 参数与受约束区间。
 *
 * <p>每组候选参数先搜索舒适区间，再搜索必须包含舒适区间的平衡区间，最后在正确冷热侧
 * 搜索且不得与平衡区间重叠的节能区间。该结构复现了阶段二的业务约束。</p>
 */
public final class NestedExclusiveJointExperiment {
    private NestedExclusiveJointExperiment() {
    }

    /**
     * 运行阶段二制冷、制热分工况联合优化。
     *
     * @param args 唯一参数为筛选后的个人级 CSV 路径
     * @throws Exception CSV 无法读取时抛出
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("用法: NestedExclusiveJointExperiment <filtered-person-level.csv>");
            return;
        }
        Path path = Path.of(args[0]);
        System.out.println("阶段二：嵌套舒适/平衡与互斥节能区间联合搜索");
        for (String context : List.of("cooling", "heating")) {
            System.out.println(search(ChineseExperimentSupport.readSamples(path, context), context).describe());
        }
    }

    /**
     * 在一个空调工况中搜索满足嵌套和方向约束的参数与区间。
     *
     * @param samples 单一工况的个人级样本
     * @param context cooling 或 heating
     * @return 最优候选参数、三个受约束 PMV 区间及加权 F1
     */
    public static SearchResult search(List<Sample> samples, String context) {
        if (!context.equals("cooling") && !context.equals("heating")) {
            throw new IllegalArgumentException("阶段二仅支持 cooling 或 heating");
        }
        SearchResult best = null;
        for (Parameters parameters : HistoricalCandidateGenerator.stageTwo(context)) {
            double[] pmvs = ChineseExperimentSupport.pmvValues(samples, parameters);
            Interval comfort = ChineseExperimentSupport.bestInterval(pmvs,
                    ChineseExperimentSupport.labels(samples, context, Mode.COMFORT, LabelScheme.NESTED_EXCLUSIVE),
                    new ChineseExperimentSupport.IntervalSearchSpec(-3.0, 3.0, 0.8, null, null));
            Interval balance = ChineseExperimentSupport.bestInterval(pmvs,
                    ChineseExperimentSupport.labels(samples, context, Mode.BALANCE, LabelScheme.NESTED_EXCLUSIVE),
                    new ChineseExperimentSupport.IntervalSearchSpec(
                            -3.0, 3.0, 1.2, comfort.low(), comfort.high()));
            Interval energy = energyInterval(pmvs, samples, context, balance);
            if (energy == null) {
                continue;
            }
            double score = 0.50 * comfort.metrics().f1() + 0.30 * balance.metrics().f1() + 0.20 * energy.metrics().f1();
            SearchResult candidate = new SearchResult(context, samples.size(), parameters, comfort, balance, energy, score);
            if (best == null || candidate.weightedF1 > best.weightedF1) {
                best = candidate;
            }
        }
        return best;
    }

    /**
     * 在平衡区间外侧搜索节能区间；若剩余 PMV 空间不足则返回 null 丢弃该候选参数。
     *
     * @param pmvs 当前参数下的样本 PMV
     * @param samples 当前工况样本
     * @param context cooling 或 heating
     * @param balance 已确定的平衡区间
     * @return 正确冷热侧的节能区间，或无可行区间时返回 null
     */
    private static Interval energyInterval(double[] pmvs, List<Sample> samples, String context, Interval balance) {
        boolean[] target = ChineseExperimentSupport.labels(samples, context, Mode.ENERGY, LabelScheme.NESTED_EXCLUSIVE);
        if (context.equals("cooling")) {
            double minimum = Math.max(0.0, balance.high() + 0.1);
            if (minimum > 3.0) {
                return null;
            }
            return ChineseExperimentSupport.bestInterval(pmvs, target,
                    new ChineseExperimentSupport.IntervalSearchSpec(minimum, 3.0, 1.5, null, null));
        }
        double maximum = Math.min(0.0, balance.low() - 0.1);
        if (maximum < -3.0) {
            return null;
        }
        return ChineseExperimentSupport.bestInterval(pmvs, target,
                new ChineseExperimentSupport.IntervalSearchSpec(-3.0, maximum, 1.5, null, null));
    }

    /** 阶段二单一工况的最优参数、受约束区间和指标。 */
    public record SearchResult(String context, int sampleCount, Parameters parameters, Interval comfort,
                               Interval balance, Interval energy, double weightedF1) {
        /** @return 适合命令行输出的阶段二结果摘要。 */
        public String describe() {
            return "%s: n=%d, score=%.4f, params=%s%n  comfort=%s%n  balance=%s%n  energy=%s".formatted(
                    context, sampleCount, weightedF1, parameters, comfort, balance, energy);
        }
    }
}

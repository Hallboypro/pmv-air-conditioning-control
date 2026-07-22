package com.spacecomfort.control.experiments.china.stage1;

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
 * 阶段一复现实验：在旧的重叠标签口径下，比较混合工况与分工况的 PMV 参数和区间联合搜索。
 *
 * <p>旧口径的节能标签会与舒适/平衡标签重叠，因此本类的定位是复现实验迭代，
 * 而不是生成最终部署参数。搜索使用历史完整候选口径（3 个手工候选加 4,500 个随机候选）。</p>
 */
public final class ContextSplitJointExperiment {
    private ContextSplitJointExperiment() {
    }

    /**
     * 运行阶段一实验。
     *
     * @param args 唯一参数为筛选后的个人级 CSV 路径
     * @throws Exception CSV 无法读取时抛出
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("用法: ContextSplitJointExperiment <filtered-person-level.csv>");
            return;
        }
        Path path = Path.of(args[0]);
        System.out.println("阶段一：旧标签口径下的混合工况与分工况搜索");
        System.out.println("混合工况基线:\n" + searchMixed(ChineseExperimentSupport.readSamples(path, null)).describe());
        for (String context : List.of("cooling", "heating", "free")) {
            SearchResult result = search(ChineseExperimentSupport.readSamples(path, context), context);
            System.out.println(result.describe());
        }
    }

    /**
     * 对单一工况执行参数与三个独立 PMV 区间的联合搜索。
     *
     * @param samples 一个工况的个人级样本
     * @param context cooling、heating 或 free
     * @return 最优参数、三个区间与加权 F1
     */
    public static SearchResult search(List<Sample> samples, String context) {
        if (samples.isEmpty()) {
            throw new IllegalArgumentException("工况没有可用样本: " + context);
        }
        SearchResult best = null;
        for (Parameters parameters : HistoricalCandidateGenerator.stageOne(context)) {
            double[] pmvs = ChineseExperimentSupport.pmvValues(samples, parameters);
            Interval comfort = ChineseExperimentSupport.bestInterval(pmvs,
                    ChineseExperimentSupport.labels(samples, context, Mode.COMFORT, LabelScheme.OLD_OVERLAPPING),
                    new ChineseExperimentSupport.IntervalSearchSpec(-3.0, 3.0, 0.8, null, null));
            Interval balance = ChineseExperimentSupport.bestInterval(pmvs,
                    ChineseExperimentSupport.labels(samples, context, Mode.BALANCE, LabelScheme.OLD_OVERLAPPING),
                    new ChineseExperimentSupport.IntervalSearchSpec(-3.0, 3.0, 1.2, null, null));
            Interval energy = ChineseExperimentSupport.bestInterval(pmvs,
                    ChineseExperimentSupport.labels(samples, context, Mode.ENERGY, LabelScheme.OLD_OVERLAPPING),
                    new ChineseExperimentSupport.IntervalSearchSpec(-3.0, 3.0, 1.5, null, null));
            double score = 0.50 * comfort.metrics().f1() + 0.30 * balance.metrics().f1() + 0.20 * energy.metrics().f1();
            SearchResult candidate = new SearchResult(context, samples.size(), parameters, comfort, balance, energy, score);
            if (best == null || candidate.weightedF1 > best.weightedF1) {
                best = candidate;
            }
        }
        return best;
    }

    /**
     * 在所有工况混合的样本上搜索一套共享参数和共享区间，作为分工况搜索的比较基线。
     * 节能标签依据每条样本自身的工况定义。
     *
     * @param samples 包含 cooling、heating 和 free 的个人级样本
     * @return 混合工况下的最优参数、区间和加权 F1
     */
    public static SearchResult searchMixed(List<Sample> samples) {
        if (samples.isEmpty()) {
            throw new IllegalArgumentException("混合工况没有可用样本");
        }
        boolean[] comfortTarget = mixedLabels(samples, Mode.COMFORT);
        boolean[] balanceTarget = mixedLabels(samples, Mode.BALANCE);
        boolean[] energyTarget = mixedLabels(samples, Mode.ENERGY);
        SearchResult best = null;
        for (Parameters parameters : HistoricalCandidateGenerator.stageOne("cooling")) {
            double[] pmvs = ChineseExperimentSupport.pmvValues(samples, parameters);
            Interval comfort = ChineseExperimentSupport.bestInterval(pmvs, comfortTarget,
                    new ChineseExperimentSupport.IntervalSearchSpec(-3.0, 3.0, 0.8, null, null));
            Interval balance = ChineseExperimentSupport.bestInterval(pmvs, balanceTarget,
                    new ChineseExperimentSupport.IntervalSearchSpec(-3.0, 3.0, 1.2, null, null));
            Interval energy = ChineseExperimentSupport.bestInterval(pmvs, energyTarget,
                    new ChineseExperimentSupport.IntervalSearchSpec(-3.0, 3.0, 1.5, null, null));
            double score = 0.50 * comfort.metrics().f1() + 0.30 * balance.metrics().f1() + 0.20 * energy.metrics().f1();
            SearchResult candidate = new SearchResult("mixed", samples.size(), parameters, comfort, balance, energy, score);
            if (best == null || candidate.weightedF1 > best.weightedF1) {
                best = candidate;
            }
        }
        return best;
    }

    /** 根据每条样本自己的工况，构造旧标签口径下的混合工况真值。 */
    private static boolean[] mixedLabels(List<Sample> samples, Mode mode) {
        boolean[] labels = new boolean[samples.size()];
        for (int index = 0; index < samples.size(); index++) {
            Sample sample = samples.get(index);
            labels[index] = switch (mode) {
                case COMFORT -> Math.abs(sample.tsv()) <= 0.5;
                case BALANCE -> Math.abs(sample.tsv()) <= 1.0;
                case ENERGY -> sample.context().equals("cooling") ? sample.tsv() >= 0.0 && sample.tsv() <= 1.5
                        : sample.context().equals("heating") ? sample.tsv() >= -1.5 && sample.tsv() <= 0.0
                        : Math.abs(sample.tsv()) <= 1.5;
            };
        }
        return labels;
    }

    /** 阶段一单一工况的最优参数、模式区间和指标。 */
    public record SearchResult(String context, int sampleCount, Parameters parameters, Interval comfort,
                               Interval balance, Interval energy, double weightedF1) {
        /** @return 适合命令行输出的阶段一结果摘要。 */
        public String describe() {
            return "%s: n=%d, score=%.4f, params=%s%n  comfort=%s%n  balance=%s%n  energy=%s".formatted(
                    context, sampleCount, weightedF1, parameters, comfort, balance, energy);
        }
    }
}

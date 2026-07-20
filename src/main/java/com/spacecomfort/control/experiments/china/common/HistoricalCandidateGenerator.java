package com.spacecomfort.control.experiments.china.common;

import com.spacecomfort.control.experiments.china.common.ChineseExperimentSupport.Parameters;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 生成与历史 Python 实验相同范围和数量的 PMV 参数候选。
 *
 * <p>历史实验采用“手工候选 + 4,500 个带固定种子的随机候选”，不是四维等步全排列。
 * `clo` 在 0.05 clo 离散网格取值，met、辐射温度偏移和风速比例在历史定义的连续区间采样。
 * Java 使用固定种子保证本项目内可重复；其随机数实现与 Python 不同，因此候选序列不承诺逐项字节级一致。</p>
 */
public final class HistoricalCandidateGenerator {
    /** 每个阶段、每个工况的随机候选数；连同两或三个手工候选构成完整搜索口径。 */
    public static final int RANDOM_CANDIDATE_COUNT = 4_500;

    private HistoricalCandidateGenerator() {
    }

    /** 生成阶段一旧标签联合优化的完整候选集：3 个手工候选 + 4,500 个随机候选。 */
    public static List<Parameters> stageOne(String context) {
        List<Parameters> candidates = new ArrayList<>(RANDOM_CANDIDATE_COUNT + 3);
        switch (context) {
            case "cooling" -> candidates.addAll(List.of(
                    new Parameters(0.50, 1.20, 0.00, 1.00),
                    new Parameters(0.40, 1.30, -0.50, 0.70),
                    new Parameters(0.80, 1.35, 0.70, 1.00)));
            case "heating" -> candidates.addAll(List.of(
                    new Parameters(1.00, 1.20, 0.00, 1.00),
                    new Parameters(1.30, 1.30, -0.50, 1.00),
                    new Parameters(1.50, 1.35, 0.70, 1.50)));
            case "free" -> candidates.addAll(List.of(
                    new Parameters(0.70, 1.20, 0.00, 1.00),
                    new Parameters(0.90, 1.25, -0.30, 1.20),
                    new Parameters(0.55, 1.15, 0.30, 0.80)));
            default -> throw new IllegalArgumentException("未知工况: " + context);
        }
        appendRandom(candidates, context, 20_260_710L, stageOneCloLow(context), stageOneCloHigh(context));
        return candidates;
    }

    /** 生成阶段二嵌套/互斥联合优化的完整候选集：2 个手工候选 + 4,500 个随机候选。 */
    public static List<Parameters> stageTwo(String context) {
        List<Parameters> candidates = manualAirConditionerCandidates(context);
        appendRandom(candidates, context, 20_260_713L, cloLow(context), cloHigh(context));
        return candidates;
    }

    /** 生成阶段三固定经验阈值参数优化的完整候选集：2 个手工候选 + 4,500 个随机候选。 */
    public static List<Parameters> stageThree(String context) {
        List<Parameters> candidates = manualAirConditionerCandidates(context);
        appendRandom(candidates, context, 20_260_714L, cloLow(context), cloHigh(context));
        return candidates;
    }

    /** 返回可直接写入 Markdown 的搜索空间说明表。 */
    public static String searchSpaceMarkdown(String stage, int manualCount) {
        return "| 参数 | 制冷候选 | 制热候选 | 采样步长或方式 |\n"
                + "|---|---|---|---|\n"
                + "| 手工候选 | " + manualCount + " 组 | " + manualCount + " 组 | 历史基准参数 |\n"
                + "| clo | 0.30 到 0.90 | 0.60 到 1.50 | 0.05 clo 离散步长 |\n"
                + "| met_eff | 1.00 到 1.35 | 1.00 到 1.35 | 连续均匀随机采样 |\n"
                + "| delta_tr | -1.00 到 1.00 摄氏度 | -1.00 到 1.00 摄氏度 | 连续均匀随机采样 |\n"
                + "| air_speed_scale | 0.50 到 1.60 | 0.50 到 1.60 | 连续均匀随机采样 |\n"
                + "| 随机候选 | " + RANDOM_CANDIDATE_COUNT + " 组 | " + RANDOM_CANDIDATE_COUNT + " 组 | 固定种子；" + stage + " |\n"
                + "| 总候选 | " + (RANDOM_CANDIDATE_COUNT + manualCount) + " 组 | "
                + (RANDOM_CANDIDATE_COUNT + manualCount) + " 组 | 每个工况独立搜索 |";
    }

    private static List<Parameters> manualAirConditionerCandidates(String context) {
        List<Parameters> candidates = new ArrayList<>(RANDOM_CANDIDATE_COUNT + 2);
        if (context.equals("cooling")) {
            candidates.add(new Parameters(0.50, 1.20, 0.00, 1.00));
            candidates.add(new Parameters(0.90, 1.35, -0.70, 0.65));
        } else if (context.equals("heating")) {
            candidates.add(new Parameters(1.00, 1.20, 0.00, 1.00));
            candidates.add(new Parameters(1.50, 1.35, -0.40, 1.50));
        } else {
            throw new IllegalArgumentException("阶段二和阶段三仅支持制冷或制热");
        }
        return candidates;
    }

    private static void appendRandom(List<Parameters> candidates, String context, long seed, double cloLow, double cloHigh) {
        Random random = new Random(seed + contextOffset(context));
        int cloCount = (int) Math.round((cloHigh - cloLow) / 0.05) + 1;
        for (int index = 0; index < RANDOM_CANDIDATE_COUNT; index++) {
            double clo = Math.round((cloLow + random.nextInt(cloCount) * 0.05) * 100.0) / 100.0;
            double met = 1.00 + random.nextDouble() * 0.35;
            double deltaTr = -1.00 + random.nextDouble() * 2.00;
            double speedScale = 0.50 + random.nextDouble() * 1.10;
            candidates.add(new Parameters(clo, met, deltaTr, speedScale));
        }
    }

    private static long contextOffset(String context) {
        return switch (context) {
            case "cooling" -> 0L;
            case "heating" -> 1L;
            case "free" -> 2L;
            default -> throw new IllegalArgumentException("未知工况: " + context);
        };
    }

    private static double cloLow(String context) {
        return context.equals("cooling") ? 0.30 : 0.60;
    }

    private static double cloHigh(String context) {
        return context.equals("cooling") ? 0.90 : 1.50;
    }

    private static double stageOneCloLow(String context) {
        return context.equals("free") ? 0.40 : cloLow(context);
    }

    private static double stageOneCloHigh(String context) {
        return context.equals("free") ? 1.20 : cloHigh(context);
    }
}

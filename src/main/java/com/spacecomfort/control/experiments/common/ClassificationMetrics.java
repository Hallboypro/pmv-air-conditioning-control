package com.spacecomfort.control.experiments.common;

/** PMV 模式实验使用的不可变二分类指标。 */
public record ClassificationMetrics(double precision, double recall, double f1, int truePositive, int falsePositive,
                                    int falseNegative) {
    /**
     * 根据二分类真值和预测值计算指标。
     *
     * @param actual 真实正负标签
     * @param predicted 预测正负标签
     * @return Precision、Recall、F1 以及混淆矩阵计数
     */
    public static ClassificationMetrics calculate(boolean[] actual, boolean[] predicted) {
        if (actual.length != predicted.length) {
            throw new IllegalArgumentException("actual and predicted arrays must have the same size");
        }
        int tp = 0;
        int fp = 0;
        int fn = 0;
        for (int index = 0; index < actual.length; index++) {
            if (predicted[index] && actual[index]) {
                tp++;
            } else if (predicted[index]) {
                fp++;
            } else if (actual[index]) {
                fn++;
            }
        }
        double precision = tp + fp == 0 ? 0.0 : (double) tp / (tp + fp);
        double recall = tp + fn == 0 ? 0.0 : (double) tp / (tp + fn);
        double f1 = precision + recall == 0.0 ? 0.0 : 2.0 * precision * recall / (precision + recall);
        return new ClassificationMetrics(precision, recall, f1, tp, fp, fn);
    }
}

package com.spacecomfort.control.experiments.ml;

import java.util.Arrays;

/**
 * 面向本项目五项热舒适输入的轻量二分类梯度提升树。
 *
 * <p>采用逻辑损失的逐轮残差拟合，单棵回归树最大深度为 3。实现刻意只依赖 Java 标准库，
 * 用于复现实验训练；它不是替代通用机器学习平台的完整框架。</p>
 */
public final class BinaryGradientBoosting {
    private static final int BIN_COUNT = 32;
    private final int treeCount;
    private final int maxDepth;
    private final double learningRate;
    private double initialScore;
    private Tree[] trees;

    /**
     * @param treeCount 提升轮数
     * @param maxDepth 每棵回归树最大深度
     * @param learningRate 每棵树的收缩系数
     */
    public BinaryGradientBoosting(int treeCount, int maxDepth, double learningRate) {
        this.treeCount = treeCount;
        this.maxDepth = maxDepth;
        this.learningRate = learningRate;
    }

    /**
     * 使用二分类标签训练模型。
     *
     * @param features 行为样本、列为特征的二维数组
     * @param labels 取值为 0 或 1 的目标标签
     */
    public void fit(double[][] features, int[] labels) {
        if (features.length == 0 || features.length != labels.length) {
            throw new IllegalArgumentException("训练特征和标签不能为空且行数相同");
        }
        int positive = 0;
        for (int label : labels) positive += label;
        double rate = Math.max(1E-6, Math.min(1.0 - 1E-6, (double) positive / labels.length));
        initialScore = Math.log(rate / (1.0 - rate));
        double[] scores = new double[labels.length];
        Arrays.fill(scores, initialScore);
        double[][] thresholds = buildThresholds(features);
        trees = new Tree[treeCount];
        for (int round = 0; round < treeCount; round++) {
            double[] residuals = new double[labels.length];
            double[] hessians = new double[labels.length];
            for (int row = 0; row < labels.length; row++) {
                double probability = sigmoid(scores[row]);
                residuals[row] = labels[row] - probability;
                hessians[row] = Math.max(1E-6, probability * (1.0 - probability));
            }
            Tree tree = Tree.fit(features, residuals, hessians, thresholds, maxDepth);
            trees[round] = tree;
            for (int row = 0; row < labels.length; row++) scores[row] += learningRate * tree.predict(features[row]);
        }
    }

    /** @return 正类预测概率。 */
    public double probability(double[] feature) {
        if (trees == null) throw new IllegalStateException("模型尚未训练");
        double score = initialScore;
        for (Tree tree : trees) score += learningRate * tree.predict(feature);
        return sigmoid(score);
    }

    /** @return 概率大于等于 0.5 时返回 true。 */
    public boolean predict(double[] feature) {
        return probability(feature) >= 0.5;
    }

    private static double[][] buildThresholds(double[][] features) {
        int width = features[0].length;
        double[][] thresholds = new double[width][BIN_COUNT - 1];
        for (int column = 0; column < width; column++) {
            double[] values = new double[features.length];
            for (int row = 0; row < features.length; row++) values[row] = features[row][column];
            Arrays.sort(values);
            for (int bin = 1; bin < BIN_COUNT; bin++) {
                int index = (int) Math.round((values.length - 1) * bin / (double) BIN_COUNT);
                thresholds[column][bin - 1] = values[index];
            }
        }
        return thresholds;
    }

    private static double sigmoid(double value) {
        if (value >= 0.0) return 1.0 / (1.0 + Math.exp(-value));
        double exp = Math.exp(value);
        return exp / (1.0 + exp);
    }

    /** 单棵以残差平方误差为切分目标的回归树。 */
    private record Tree(Node root) {
        static Tree fit(double[][] features, double[] target, double[] hessians, double[][] thresholds, int maxDepth) {
            int[] all = new int[features.length];
            for (int index = 0; index < all.length; index++) all[index] = index;
            return new Tree(build(features, target, hessians, thresholds, all, 0, maxDepth));
        }

        double predict(double[] feature) {
            return root.predict(feature);
        }

        private static Node build(double[][] x, double[] y, double[] hessians, double[][] thresholds, int[] rows, int depth, int maxDepth) {
            double sum = 0.0;
            double squared = 0.0;
            double hessianSum = 0.0;
            for (int row : rows) {
                sum += y[row];
                squared += y[row] * y[row];
                hessianSum += hessians[row];
            }
            double leafValue = Math.max(-4.0, Math.min(4.0, sum / Math.max(1E-6, hessianSum)));
            if (depth >= maxDepth || rows.length < 12) return Node.leaf(leafValue);
            double parentSse = squared - sum * sum / rows.length;
            Split split = bestSplit(x, y, thresholds, rows, parentSse);
            if (split == null || split.gain < 1E-9 || split.left.length == 0 || split.right.length == 0) return Node.leaf(leafValue);
            return Node.branch(split.feature, split.threshold,
                    build(x, y, hessians, thresholds, split.left, depth + 1, maxDepth),
                    build(x, y, hessians, thresholds, split.right, depth + 1, maxDepth));
        }

        private static Split bestSplit(double[][] x, double[] y, double[][] thresholds, int[] rows, double parentSse) {
            Split best = null;
            int width = x[0].length;
            for (int feature = 0; feature < width; feature++) {
                int bins = thresholds[feature].length + 1;
                int[] counts = new int[bins];
                double[] sums = new double[bins];
                double[] squares = new double[bins];
                for (int row : rows) {
                    int bin = lowerBound(thresholds[feature], x[row][feature]);
                    if (bin >= bins) bin = bins - 1;
                    counts[bin]++;
                    sums[bin] += y[row];
                    squares[bin] += y[row] * y[row];
                }
                int leftCount = 0;
                double leftSum = 0.0;
                double leftSquare = 0.0;
                double totalSum = 0.0;
                double totalSquare = 0.0;
                for (int bin = 0; bin < bins; bin++) {
                    totalSum += sums[bin];
                    totalSquare += squares[bin];
                }
                for (int bin = 0; bin < bins - 1; bin++) {
                    leftCount += counts[bin];
                    leftSum += sums[bin];
                    leftSquare += squares[bin];
                    int rightCount = rows.length - leftCount;
                    if (leftCount < 6 || rightCount < 6) continue;
                    double leftSse = leftSquare - leftSum * leftSum / leftCount;
                    double rightSum = totalSum - leftSum;
                    double rightSse = (totalSquare - leftSquare) - rightSum * rightSum / rightCount;
                    double gain = parentSse - leftSse - rightSse;
                    if (best == null || gain > best.gain) {
                        int[] left = new int[leftCount];
                        int[] right = new int[rightCount];
                        int li = 0;
                        int ri = 0;
                        double threshold = thresholds[feature][bin];
                        for (int row : rows) {
                            if (x[row][feature] <= threshold) left[li++] = row;
                            else right[ri++] = row;
                        }
                        best = new Split(feature, threshold, gain, left, right);
                    }
                }
            }
            return best;
        }

        /** 返回第一个大于等于 value 的阈值位置；重复阈值也稳定归入左侧。 */
        private static int lowerBound(double[] values, double value) {
            int low = 0;
            int high = values.length;
            while (low < high) {
                int middle = (low + high) >>> 1;
                if (values[middle] < value) low = middle + 1;
                else high = middle;
            }
            return low;
        }
    }

    /** 决策树节点；叶节点只保存残差均值。 */
    private record Node(int feature, double threshold, double value, Node left, Node right) {
        static Node leaf(double value) { return new Node(-1, 0.0, value, null, null); }
        static Node branch(int feature, double threshold, Node left, Node right) {
            return new Node(feature, threshold, 0.0, left, right);
        }
        double predict(double[] input) {
            if (feature < 0) return value;
            return input[feature] <= threshold ? left.predict(input) : right.predict(input);
        }
    }

    private record Split(int feature, double threshold, double gain, int[] left, int[] right) {
    }
}

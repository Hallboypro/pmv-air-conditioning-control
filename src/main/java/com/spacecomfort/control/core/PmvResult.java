package com.spacecomfort.control.core;

/**
 * 一次 PMV 计算的结果。
 *
 * @param pmv 预测平均热感觉，通常按 -3 至 3 的量表解释
 * @param ppd 预测不满意率，单位为百分比
 * @param waterVaporPressurePa PMV 公式使用的水蒸气分压，单位为 Pa
 */
public record PmvResult(double pmv, double ppd, double waterVaporPressurePa) {
}

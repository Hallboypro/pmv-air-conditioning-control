package com.spacecomfort.control.deployment;

/**
 * 一个模式的 PMV 接受区间及其枚举得到的温度区间。
 *
 * @param mode 控制模式
 * @param minimumPmv 包含边界的 PMV 下限
 * @param maximumPmv 包含边界的 PMV 上限
 * @param minimumTemperatureC 落在 PMV 区间内的首个枚举温度
 * @param maximumTemperatureC 落在 PMV 区间内的末个枚举温度
 * @param targetPmv 用于计算建议设定温度的 PMV 目标值
 * @param targetTemperatureC 对应目标 PMV 的建议设定温度
 */
public record ModeRange(
        ControlMode mode,
        double minimumPmv,
        double maximumPmv,
        double minimumTemperatureC,
        double maximumTemperatureC,
        double targetPmv,
        double targetTemperatureC) {

    /** @return 给定 PMV 是否位于该模式的包含边界区间内。 */
    public boolean containsPmv(double pmv) {
        return pmv >= minimumPmv && pmv <= maximumPmv;
    }
}

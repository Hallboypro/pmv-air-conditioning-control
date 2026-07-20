package com.spacecomfort.control.deployment;

/** 标识最终控制模型使用的空调冷热方向。 */
public enum HvacContext {
    COOLING(1.0, 0.5, 1.0),
    HEATING(-1.0, -0.5, -1.0);

    private final double energyDirection;
    private final double balanceTargetPmv;
    private final double energyTargetPmv;

    HvacContext(double energyDirection, double balanceTargetPmv, double energyTargetPmv) {
        this.energyDirection = energyDirection;
        this.balanceTargetPmv = balanceTargetPmv;
        this.energyTargetPmv = energyTargetPmv;
    }

    /** @return 制冷节能侧返回 +1，制热节能侧返回 -1。 */
    public double energyDirection() {
        return energyDirection;
    }

    /** @return 平衡模式使用的 PMV 目标值。 */
    public double balanceTargetPmv() {
        return balanceTargetPmv;
    }

    /** @return 节能模式使用的 PMV 目标值。 */
    public double energyTargetPmv() {
        return energyTargetPmv;
    }
}

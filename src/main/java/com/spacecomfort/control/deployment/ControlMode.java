package com.spacecomfort.control.deployment;

/** 控制系统对外提供的三种空调运行模式。 */
public enum ControlMode {
    COMFORT(0.0),
    BALANCE(Double.NaN),
    ENERGY(Double.NaN);

    private final double fixedTargetPmv;

    ControlMode(double fixedTargetPmv) {
        this.fixedTargetPmv = fixedTargetPmv;
    }

    /** @return 与工况无关的 PMV 目标值；需按工况确定时返回 NaN。 */
    public double fixedTargetPmv() {
        return fixedTargetPmv;
    }
}

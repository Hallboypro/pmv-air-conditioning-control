package com.spacecomfort.control.deployment;

/**
 * 选择控制器计算判定 PMV 时采用的温度来源。
 */
public enum PmvDecisionTemperatureSource {
    /** 使用室内传感器测得的当前空气温度，推荐且为默认设置。 */
    INDOOR_TEMPERATURE,

    /** 使用空调控制系统中的当前设定温度。 */
    AIR_CONDITIONER_SETPOINT
}

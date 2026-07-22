package com.spacecomfort.control.deployment;

/**
 * 本次控制计算实际采用的环境传感器值及默认值回退状态。
 *
 * @param relativeHumidityPercent 实际用于 PMV 计算的相对湿度
 * @param airSpeedMps 实际用于 PMV 计算的传感器空气流速，尚未乘工况校准系数
 * @param relativeHumidityDefaulted 是否因湿度读数无效而使用默认值
 * @param airSpeedDefaulted 是否因风速读数无效而使用默认值
 */
public record SensorInputStatus(
        double relativeHumidityPercent,
        double airSpeedMps,
        boolean relativeHumidityDefaulted,
        boolean airSpeedDefaulted) {

    /** @return 本周期是否至少有一个传感器输入使用了默认值 */
    public boolean usedAnyDefault() {
        return relativeHumidityDefaulted || airSpeedDefaulted;
    }

    /** @return 适合写入控制日志或网页的中文回退说明 */
    public String fallbackDescription() {
        if (!usedAnyDefault()) {
            return "湿度和风速均使用传感器实测值。";
        }
        if (relativeHumidityDefaulted && airSpeedDefaulted) {
            return "湿度与风速读数无效，已使用默认值 50% 和 0.10 m/s。";
        }
        if (relativeHumidityDefaulted) {
            return "湿度读数无效，已使用默认值 50%。";
        }
        return "风速读数无效，已使用默认值 0.10 m/s。";
    }
}

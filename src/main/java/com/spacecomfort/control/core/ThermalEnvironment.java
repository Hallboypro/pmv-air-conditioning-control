package com.spacecomfort.control.core;

/**
 * PMV 计算使用的室内热环境输入。
 *
 * @param airTemperatureC 空气温度，单位摄氏度
 * @param meanRadiantTemperatureC 平均辐射温度，单位摄氏度
 * @param airSpeedMps 人体局部空气流速，单位 m/s
 * @param relativeHumidityPercent 相对湿度，单位百分比
 */
public record ThermalEnvironment(
        double airTemperatureC,
        double meanRadiantTemperatureC,
        double airSpeedMps,
        double relativeHumidityPercent) {
}

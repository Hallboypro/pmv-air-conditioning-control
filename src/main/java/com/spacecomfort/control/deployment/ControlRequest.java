package com.spacecomfort.control.deployment;

/**
 * 已部署 PMV 控制器需要的实时输入。
 *
 * @param context 当前空调冷热方向
 * @param mode 请求的舒适、平衡或节能模式
 * @param decisionTemperatureSource 计算判定 PMV 时采用的温度来源
 * @param indoorAirTemperatureC 实测室内空气温度
 * @param relativeHumidityPercent 实测相对湿度
 * @param airSpeedMps 实测空气流速
 * @param currentSetpointC 当前空调设定温度
 * @param minimumSetpointC 设备允许的最小设定温度
 * @param maximumSetpointC 设备允许的最大设定温度
 */
public record ControlRequest(
        HvacContext context,
        ControlMode mode,
        PmvDecisionTemperatureSource decisionTemperatureSource,
        double indoorAirTemperatureC,
        double relativeHumidityPercent,
        double airSpeedMps,
        double currentSetpointC,
        double minimumSetpointC,
        double maximumSetpointC) {

    /**
     * 使用默认的室内温度判定方式创建请求，兼容未显式指定温度来源的调用方。
     *
     * @param context 当前空调冷热方向
     * @param mode 请求的控制模式
     * @param indoorAirTemperatureC 实测室内空气温度
     * @param relativeHumidityPercent 实测相对湿度
     * @param airSpeedMps 实测空气流速
     * @param currentSetpointC 当前空调设定温度
     * @param minimumSetpointC 设备允许的最小设定温度
     * @param maximumSetpointC 设备允许的最大设定温度
     */
    public ControlRequest(
            HvacContext context,
            ControlMode mode,
            double indoorAirTemperatureC,
            double relativeHumidityPercent,
            double airSpeedMps,
            double currentSetpointC,
            double minimumSetpointC,
            double maximumSetpointC) {
        this(context, mode, PmvDecisionTemperatureSource.INDOOR_TEMPERATURE,
                indoorAirTemperatureC, relativeHumidityPercent, airSpeedMps,
                currentSetpointC, minimumSetpointC, maximumSetpointC);
    }

    /** 在控制计算前校验物理输入与设备温度边界。 */
    public void validate() {
        if (context == null || mode == null || decisionTemperatureSource == null) {
            throw new IllegalArgumentException("context, mode and decision temperature source are required");
        }
        if (relativeHumidityPercent < 0.0 || relativeHumidityPercent > 100.0) {
            throw new IllegalArgumentException("relative humidity must be between 0 and 100 percent");
        }
        if (airSpeedMps < 0.0) {
            throw new IllegalArgumentException("air speed must not be negative");
        }
        if (minimumSetpointC >= maximumSetpointC) {
            throw new IllegalArgumentException("minimum setpoint must be lower than maximum setpoint");
        }
    }
}

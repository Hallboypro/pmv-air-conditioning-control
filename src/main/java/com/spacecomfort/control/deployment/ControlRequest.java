package com.spacecomfort.control.deployment;

/**
 * 已部署 PMV 控制器需要的实时输入。
 *
 * @param context 当前空调冷热方向
 * @param mode 请求的舒适、平衡或节能模式
 * @param decisionTemperatureSource 计算判定 PMV 时采用的温度来源
 * @param indoorAirTemperatureC 实测室内空气温度
 * @param relativeHumidityPercent 实测相对湿度；读取失败可传 {@link Double#NaN}
 * @param airSpeedMps 实测空气流速；读取失败可传 {@link Double#NaN}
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

    /** 湿度传感器无有效读数时采用的办公环境默认相对湿度。 */
    public static final double DEFAULT_RELATIVE_HUMIDITY_PERCENT = 50.0;

    /** 风速传感器无有效读数时采用的办公环境默认空气流速。 */
    public static final double DEFAULT_AIR_SPEED_MPS = 0.10;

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

    /**
     * 在控制计算前校验不可缺失的输入与设备温度边界。
     *
     * <p>湿度和风速属于可降级传感器输入，其无效值由 {@link #resolvedRelativeHumidityPercent()}
     * 和 {@link #resolvedAirSpeedMps()} 回退为默认值，因此不在此处中断控制周期。</p>
     */
    public void validate() {
        if (context == null || mode == null || decisionTemperatureSource == null) {
            throw new IllegalArgumentException("context, mode and decision temperature source are required");
        }
        if (!Double.isFinite(indoorAirTemperatureC) || !Double.isFinite(currentSetpointC)
                || !Double.isFinite(minimumSetpointC) || !Double.isFinite(maximumSetpointC)) {
            throw new IllegalArgumentException("temperature inputs and equipment bounds must be finite");
        }
        if (minimumSetpointC >= maximumSetpointC) {
            throw new IllegalArgumentException("minimum setpoint must be lower than maximum setpoint");
        }
    }

    /**
     * 返回本次计算实际使用的相对湿度。
     *
     * @return 原始读数有效时返回原值，否则返回 {@value #DEFAULT_RELATIVE_HUMIDITY_PERCENT}
     */
    public double resolvedRelativeHumidityPercent() {
        return hasValidRelativeHumidity()
                ? relativeHumidityPercent
                : DEFAULT_RELATIVE_HUMIDITY_PERCENT;
    }

    /**
     * 返回本次计算实际使用的空气流速。
     *
     * @return 原始读数有效时返回原值，否则返回 {@value #DEFAULT_AIR_SPEED_MPS} m/s
     */
    public double resolvedAirSpeedMps() {
        return hasValidAirSpeed() ? airSpeedMps : DEFAULT_AIR_SPEED_MPS;
    }

    /** @return 湿度读数是否缺失或超出 0% 到 100% 的物理范围 */
    public boolean usesDefaultRelativeHumidity() {
        return !hasValidRelativeHumidity();
    }

    /** @return 风速读数是否缺失或为负值 */
    public boolean usesDefaultAirSpeed() {
        return !hasValidAirSpeed();
    }

    private boolean hasValidRelativeHumidity() {
        return Double.isFinite(relativeHumidityPercent)
                && relativeHumidityPercent >= 0.0
                && relativeHumidityPercent <= 100.0;
    }

    private boolean hasValidAirSpeed() {
        return Double.isFinite(airSpeedMps) && airSpeedMps >= 0.0;
    }
}

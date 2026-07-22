package com.spacecomfort.control.core;

/**
 * 基于 Fanger 热平衡框架计算 PMV 和 PPD。
 * 输入为空气温度、平均辐射温度、风速、相对湿度、代谢率和服装热阻。
 *
 * <p>每次调用都会按传入温度和相对湿度计算水蒸气分压。因此枚举候选设定温度时，
 * 相对湿度保持不变，但水蒸气分压会随每个枚举温度点变化。</p>
 */
public final class PmvCalculator {
    private static final double MET_TO_W_PER_M2 = 58.15;
    private static final double CLO_TO_M2_K_PER_W = 0.155;

    /**
     * 计算 PMV、PPD 与水蒸气分压。
     *
     * @param environment 空气温度、辐射温度、风速和相对湿度
     * @param occupant 代谢率和服装热阻
     * @return 计算得到的 PMV/PPD 结果
     */
    public PmvResult calculate(ThermalEnvironment environment, OccupantParameters occupant) {
        if (environment == null || occupant == null) {
            throw new IllegalArgumentException("environment and occupant parameters are required");
        }
        if (occupant.metabolicRateMet() <= 0.0 || occupant.clothingInsulationClo() < 0.0) {
            throw new IllegalArgumentException("met must be positive and clo must not be negative");
        }

        double ta = environment.airTemperatureC();
        double tr = environment.meanRadiantTemperatureC();
        double velocity = Math.max(0.0, environment.airSpeedMps());
        double metabolicHeat = occupant.metabolicRateMet() * MET_TO_W_PER_M2;
        double externalWork = 0.0; // 办公静坐外功可忽略。
        double mw = metabolicHeat - externalWork;
        double icl = occupant.clothingInsulationClo() * CLO_TO_M2_K_PER_W;
        double fcl = clothingAreaFactor(icl);
        double pa = waterVaporPressurePa(ta, environment.relativeHumidityPercent());
        double tcl = clothingSurfaceTemperature(environment, mw, icl, fcl);
        double hc = convectionCoefficient(ta, velocity, tcl);

        double thermalLoad = mw
                - 3.05e-3 * (5733.0 - 6.99 * mw - pa)
                - 0.42 * (mw - 58.15)
                - 1.7e-5 * metabolicHeat * (5867.0 - pa)
                - 0.0014 * metabolicHeat * (34.0 - ta)
                - 3.96e-8 * fcl * (Math.pow(tcl + 273.0, 4) - Math.pow(tr + 273.0, 4))
                - fcl * hc * (tcl - ta);

        double pmv = (0.303 * Math.exp(-0.036 * metabolicHeat) + 0.028) * thermalLoad;
        double ppd = 100.0 - 95.0 * Math.exp(-0.03353 * Math.pow(pmv, 4) - 0.2179 * Math.pow(pmv, 2));
        return new PmvResult(pmv, ppd, pa);
    }

    /**
     * 根据温度和相对湿度计算水蒸气分压。
     *
     * @param airTemperatureC 空气温度，单位摄氏度
     * @param relativeHumidityPercent 相对湿度，单位百分比
     * @return 水蒸气分压，单位 Pa
     */
    public double waterVaporPressurePa(double airTemperatureC, double relativeHumidityPercent) {
        double saturationPressure = 610.5 * Math.exp(17.2694 * airTemperatureC / (airTemperatureC + 237.3));
        return clamp(relativeHumidityPercent, 0.0, 100.0) / 100.0 * saturationPressure;
    }

    private double clothingAreaFactor(double icl) {
        return icl <= 0.078 ? 1.0 + 1.29 * icl : 1.05 + 0.645 * icl;
    }

    private double clothingSurfaceTemperature(
            ThermalEnvironment environment,
            double mw,
            double icl,
            double fcl) {
        double ta = environment.airTemperatureC();
        double tr = environment.meanRadiantTemperatureC();
        double velocity = Math.max(0.0, environment.airSpeedMps());
        if (icl <= 0.0) {
            return 35.7 - 0.028 * mw;
        }
        double taa = ta + 273.0;
        double tra = tr + 273.0;
        double p1 = icl * fcl;
        double p2 = p1 * 3.96;
        double p3 = p1 * 100.0;
        double p4 = p1 * taa;
        double p5 = 308.7 - 0.028 * mw + p2 * Math.pow(tra / 100.0, 4);
        double xn = taa / 100.0;
        double xf = (taa + (35.5 - ta) / (3.5 * icl + 0.1)) / 100.0;

        for (int iteration = 0; iteration < 150; iteration++) {
            xf = (xf + xn) / 2.0;
            double candidateTcl = 100.0 * xf - 273.0;
            double hc = convectionCoefficient(ta, velocity, candidateTcl);
            xn = (p5 + p4 * hc - p2 * Math.pow(xf, 4)) / (100.0 + p3 * hc);
            if (Math.abs(xn - xf) <= 0.00015) {
                break;
            }
        }
        return 100.0 * xn - 273.0;
    }

    private double convectionCoefficient(double ta, double velocity, double tcl) {
        double naturalConvection = 2.38 * Math.pow(Math.abs(tcl - ta), 0.25);
        double forcedConvection = 12.1 * Math.sqrt(velocity);
        return Math.max(naturalConvection, forcedConvection);
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}

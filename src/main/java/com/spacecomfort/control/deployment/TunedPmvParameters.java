package com.spacecomfort.control.deployment;

/**
 * 在中国个人级热舒适数据上校准得到的有效 PMV 参数。
 * 参数代表某一工况下办公人群的整体有效值，而非某个个体实测到的衣着或活动水平。
 *
 * @param clothingClo 固定有效服装热阻
 * @param metabolicRateMet 固定有效代谢率
 * @param radiantTemperatureOffsetC 按 Tr = Ta + offset 计算的辐射温度偏移
 * @param airSpeedScale 从传感器风速换算到有效局部风速的比例系数
 */
public record TunedPmvParameters(
        double clothingClo,
        double metabolicRateMet,
        double radiantTemperatureOffsetC,
        double airSpeedScale) {

    /**
     * 返回已知制冷或制热工况的部署参数。
     *
     * @param context 空调工况
     * @return 校准后的 PMV 参数
     */
    public static TunedPmvParameters forContext(HvacContext context) {
        return switch (context) {
            case COOLING -> new TunedPmvParameters(0.35, 1.3306, -0.9544, 0.5767);
            case HEATING -> new TunedPmvParameters(0.90, 1.3310, -0.9521, 1.5954);
        };
    }
}

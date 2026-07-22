package com.spacecomfort.control.core;

/**
 * PMV 计算使用的人体活动与着装参数。
 *
 * @param metabolicRateMet 代谢率，单位 met
 * @param clothingInsulationClo 服装热阻，单位 clo
 */
public record OccupantParameters(
        double metabolicRateMet,
        double clothingInsulationClo) {
}

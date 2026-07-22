package com.spacecomfort.control.deployment;

import com.spacecomfort.control.core.PmvResult;

import java.util.List;

/**
 * 返回给空调系统集成层或网页界面的控制决策与过程数据。
 *
 * @param context 已评估的空调冷热方向
 * @param mode 已评估的运行模式
 * @param parameters 本次计算使用的校准参数
 * @param sensorInputStatus 本次实际采用的湿度、风速及默认值回退状态
 * @param currentIndoorPmv 实测室内温度对应的 PMV/PPD
 * @param currentSetpointPmv 当前空调设定温度对应的 PMV/PPD
 * @param decisionTemperatureSource 本次实际采用的判定温度来源
 * @param decisionTemperatureC 本次用于判断是否调温的温度
 * @param decisionPmv 判定温度对应的 PMV/PPD
 * @param activeModeRange 当前请求模式的 PMV 与温度区间
 * @param allModeRanges 同一输入下三种模式的区间
 * @param shouldAdjust 所选判定温度的 PMV 是否在请求模式区间外
 * @param recommendedSetpointC 需要调整时的目标设定温度
 * @param decisionReason 面向调用方的简短控制原因
 */
public record ControlResponse(
        HvacContext context,
        ControlMode mode,
        TunedPmvParameters parameters,
        SensorInputStatus sensorInputStatus,
        PmvResult currentIndoorPmv,
        PmvResult currentSetpointPmv,
        PmvDecisionTemperatureSource decisionTemperatureSource,
        double decisionTemperatureC,
        PmvResult decisionPmv,
        ModeRange activeModeRange,
        List<ModeRange> allModeRanges,
        boolean shouldAdjust,
        double recommendedSetpointC,
        String decisionReason) {
}

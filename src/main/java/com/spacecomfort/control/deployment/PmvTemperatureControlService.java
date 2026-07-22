package com.spacecomfort.control.deployment;

import com.spacecomfort.control.core.PmvCalculator;
import com.spacecomfort.control.core.OccupantParameters;
import com.spacecomfort.control.core.PmvResult;
import com.spacecomfort.control.core.ThermalEnvironment;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 最终校准 PMV 路线的部署控制服务。
 *
 * <p>服务使用固定经验 PMV 阈值：舒适 [-0.5, 0.5]，平衡 [-1.0, 1.0]，
 * 制冷节能 [1.0, 2.0]，制热节能 [-2.0, -1.0]。它按 0.1℃ 枚举设备允许温度，
 * 生成连续温度段，并由 PMV=0、±0.5、±1 计算目标设定温度。</p>
 */
public final class PmvTemperatureControlService {
    private static final double ENUMERATION_STEP_C = 0.1;
    private static final double MIN_EFFECTIVE_AIR_SPEED_MPS = 0.02;
    private static final double MAX_EFFECTIVE_AIR_SPEED_MPS = 0.80;

    private final PmvCalculator calculator;

    /** 使用标准 PMV 计算器创建控制服务。 */
    public PmvTemperatureControlService() {
        this(new PmvCalculator());
    }

    /**
     * 使用指定 PMV 计算器创建控制服务，便于集成测试。
     *
     * @param calculator PMV 计算器实现
     */
    public PmvTemperatureControlService(PmvCalculator calculator) {
        this.calculator = calculator;
    }

    /**
     * 按请求指定的温度来源评估是否需要调温，并生成三种模式温度段。
     *
     * @param request 实时控制请求
     * @return 控制决策、PMV/PPD、建议目标温度及全部模式区间
     */
    public ControlResponse evaluate(ControlRequest request) {
        request.validate();
        TunedPmvParameters parameters = TunedPmvParameters.forContext(request.context());
        SensorInputStatus sensorStatus = new SensorInputStatus(
                request.resolvedRelativeHumidityPercent(),
                request.resolvedAirSpeedMps(),
                request.usesDefaultRelativeHumidity(),
                request.usesDefaultAirSpeed());
        PmvResult indoorPmv = calculateAt(request.indoorAirTemperatureC(), request, parameters);
        PmvResult setpointPmv = calculateAt(request.currentSetpointC(), request, parameters);
        double decisionTemperature = switch (request.decisionTemperatureSource()) {
            case INDOOR_TEMPERATURE -> request.indoorAirTemperatureC();
            case AIR_CONDITIONER_SETPOINT -> request.currentSetpointC();
        };
        PmvResult decisionPmv = switch (request.decisionTemperatureSource()) {
            case INDOOR_TEMPERATURE -> indoorPmv;
            case AIR_CONDITIONER_SETPOINT -> setpointPmv;
        };
        List<ModeRange> ranges = ranges(request, parameters);
        ModeRange activeRange = ranges.stream()
                .filter(range -> range.mode() == request.mode())
                .findFirst()
                .orElseThrow();
        boolean shouldAdjust = !activeRange.containsPmv(decisionPmv.pmv());
        String sourceName = decisionTemperatureSourceName(request.decisionTemperatureSource());
        String reason = shouldAdjust
                ? sourceName + "的 PMV 不在" + modeName(request.mode()) + "模式区间内，建议将空调设定为目标温度。"
                : sourceName + "的 PMV 已在" + modeName(request.mode()) + "模式区间内，保持当前空调设定。";
        if (sensorStatus.usedAnyDefault()) {
            reason += sensorStatus.fallbackDescription();
        }
        return new ControlResponse(
                request.context(), request.mode(), parameters, sensorStatus, indoorPmv, setpointPmv,
                request.decisionTemperatureSource(), decisionTemperature, decisionPmv, activeRange,
                ranges, shouldAdjust, activeRange.targetTemperatureC(), reason);
    }

    private List<ModeRange> ranges(ControlRequest request, TunedPmvParameters parameters) {
        List<ModeRange> ranges = new ArrayList<>();
        for (ControlMode mode : ControlMode.values()) {
            double[] bounds = pmvBounds(mode, request.context());
            double targetPmv = targetPmv(mode, request.context());
            List<Double> matchingTemperatures = new ArrayList<>();
            for (double temperature = request.minimumSetpointC();
                 temperature <= request.maximumSetpointC() + 1e-9;
                 temperature += ENUMERATION_STEP_C) {
                double pmv = calculateAt(temperature, request, parameters).pmv();
                if (pmv >= bounds[0] && pmv <= bounds[1]) {
                    matchingTemperatures.add(roundTenth(temperature));
                }
            }
            if (matchingTemperatures.isEmpty()) {
                throw new IllegalStateException("No available temperature matches " + mode + " within equipment bounds");
            }
            double targetTemperature = temperatureForTargetPmv(targetPmv, request, parameters);
            ranges.add(new ModeRange(
                    mode, bounds[0], bounds[1], matchingTemperatures.get(0),
                    matchingTemperatures.get(matchingTemperatures.size() - 1), targetPmv, targetTemperature));
        }
        return List.copyOf(ranges);
    }

    private PmvResult calculateAt(double temperatureC, ControlRequest request, TunedPmvParameters parameters) {
        double effectiveAirSpeed = clamp(request.resolvedAirSpeedMps() * parameters.airSpeedScale(),
                MIN_EFFECTIVE_AIR_SPEED_MPS, MAX_EFFECTIVE_AIR_SPEED_MPS);
        ThermalEnvironment environment = new ThermalEnvironment(
                temperatureC,
                temperatureC + parameters.radiantTemperatureOffsetC(),
                effectiveAirSpeed,
                request.resolvedRelativeHumidityPercent());
        OccupantParameters occupant = new OccupantParameters(
                parameters.metabolicRateMet(),
                parameters.clothingClo());
        return calculator.calculate(environment, occupant);
    }

    private double temperatureForTargetPmv(double targetPmv, ControlRequest request, TunedPmvParameters parameters) {
        return enumerate(request, parameters).stream()
                .min(Comparator.comparingDouble(point -> Math.abs(point.pmv - targetPmv)))
                .orElseThrow()
                .temperatureC;
    }

    private List<TemperaturePmv> enumerate(ControlRequest request, TunedPmvParameters parameters) {
        List<TemperaturePmv> points = new ArrayList<>();
        for (double temperature = request.minimumSetpointC();
             temperature <= request.maximumSetpointC() + 1e-9;
             temperature += ENUMERATION_STEP_C) {
            points.add(new TemperaturePmv(roundTenth(temperature), calculateAt(temperature, request, parameters).pmv()));
        }
        return points;
    }

    private double[] pmvBounds(ControlMode mode, HvacContext context) {
        return switch (mode) {
            case COMFORT -> new double[]{-0.5, 0.5};
            case BALANCE -> new double[]{-1.0, 1.0};
            case ENERGY -> context == HvacContext.COOLING ? new double[]{1.0, 2.0} : new double[]{-2.0, -1.0};
        };
    }

    private double targetPmv(ControlMode mode, HvacContext context) {
        return switch (mode) {
            case COMFORT -> 0.0;
            case BALANCE -> context.balanceTargetPmv();
            case ENERGY -> context.energyTargetPmv();
        };
    }

    private String modeName(ControlMode mode) {
        return switch (mode) {
            case COMFORT -> "舒适";
            case BALANCE -> "平衡";
            case ENERGY -> "节能";
        };
    }

    private String decisionTemperatureSourceName(PmvDecisionTemperatureSource source) {
        return switch (source) {
            case INDOOR_TEMPERATURE -> "当前室内温度";
            case AIR_CONDITIONER_SETPOINT -> "当前空调设定温度";
        };
    }

    private double roundTenth(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private record TemperaturePmv(double temperatureC, double pmv) {
    }
}

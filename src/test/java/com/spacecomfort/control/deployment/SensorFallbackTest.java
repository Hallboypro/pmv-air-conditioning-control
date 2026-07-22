package com.spacecomfort.control.deployment;

/**
 * 不依赖第三方测试框架的传感器缺失回退验证，可使用 Java 的 -ea 参数直接运行。
 */
public final class SensorFallbackTest {
    private SensorFallbackTest() {
    }

    /**
     * 验证缺失读数会回退、有效读数不会回退，并保证 PMV 结果仍为有限值。
     *
     * @param args 未使用
     */
    public static void main(String[] args) {
        PmvTemperatureControlService service = new PmvTemperatureControlService();
        ControlRequest missingSensors = new ControlRequest(
                HvacContext.COOLING, ControlMode.COMFORT,
                26.0, Double.NaN, Double.NaN, 27.0, 16.0, 32.0);
        ControlResponse fallbackResponse = service.evaluate(missingSensors);

        assert fallbackResponse.sensorInputStatus().relativeHumidityDefaulted();
        assert fallbackResponse.sensorInputStatus().airSpeedDefaulted();
        assert fallbackResponse.sensorInputStatus().relativeHumidityPercent() == 50.0;
        assert fallbackResponse.sensorInputStatus().airSpeedMps() == 0.10;
        assert Double.isFinite(fallbackResponse.decisionPmv().pmv());

        ControlRequest invalidSensors = new ControlRequest(
                HvacContext.COOLING, ControlMode.COMFORT,
                26.0, 101.0, -1.0, 27.0, 16.0, 32.0);
        ControlResponse invalidResponse = service.evaluate(invalidSensors);
        assert invalidResponse.sensorInputStatus().relativeHumidityDefaulted();
        assert invalidResponse.sensorInputStatus().airSpeedDefaulted();

        ControlRequest validSensors = new ControlRequest(
                HvacContext.HEATING, ControlMode.BALANCE,
                21.0, 45.0, 0.15, 22.0, 16.0, 32.0);
        ControlResponse measuredResponse = service.evaluate(validSensors);

        assert !measuredResponse.sensorInputStatus().usedAnyDefault();
        assert measuredResponse.sensorInputStatus().relativeHumidityPercent() == 45.0;
        assert measuredResponse.sensorInputStatus().airSpeedMps() == 0.15;
    }
}

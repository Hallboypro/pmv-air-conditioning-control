package com.spacecomfort.control.deployment;

/**
 * 面向系统集成方的命令行示例，无需启动本地网站即可验证部署接口。
 */
public final class ControlDemoMain {
    private ControlDemoMain() {
    }

    /**
     * 运行一个代表性的制冷舒适模式计算并打印控制决策。
     *
     * @param args 未使用
     */
    public static void main(String[] args) {
        ControlRequest request = new ControlRequest(
                HvacContext.COOLING, ControlMode.COMFORT,
                26.0, 50.0, 0.10, 27.0, 16.0, 32.0);
        ControlResponse response = new PmvTemperatureControlService().evaluate(request);
        System.out.printf("Decision source %s, temperature %.1f C%n",
                response.decisionTemperatureSource(), response.decisionTemperatureC());
        System.out.printf("Decision PMV %.2f, PPD %.1f%%%n", response.decisionPmv().pmv(), response.decisionPmv().ppd());
        System.out.printf("Comfort range %.1f-%.1f C, target %.1f C%n",
                response.activeModeRange().minimumTemperatureC(), response.activeModeRange().maximumTemperatureC(),
                response.recommendedSetpointC());
        System.out.println(response.decisionReason());
    }
}

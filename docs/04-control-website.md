# 本地 PMV 空调控制网站

## 作用

`com.spacecomfort.control.web.ControlWebServer` 将部署接口包装成可在本机浏览器中使用的控制台。它不是另一套算法：每次表单提交都调用 `PmvTemperatureControlService`，因此网页展示的 PMV、PPD、模式温度段、目标温度和“保持/调整”结论与系统接口一致。

## 输入

- 空调工况：制冷或制热。
- 控制模式：舒适、平衡或节能。
- 当前室内温度、相对湿度、空气流速。
- 当前空调设定温度，以及设备允许的最小/最大设定温度。

湿度或风速输入框为空、不是有效数值或超出物理范围时，网页不会中断本次控制计算，而是调用统一控制服务分别使用 `50%` 和 `0.10 m/s`。页面会显示黄色降级提示，计算过程展示的是实际采用的默认值。

## 输出

- 当前设定温度与当前室内温度的 PMV、PPD。
- 当前工况的有效 clo、met 和有效空气流速。
- 三种模式的 PMV 区间、可用温度段、目标 PMV 与目标温度。
- 当前设定是否应调整，以及可直接下发的推荐温度。
- 湿度、风速是否使用默认值的提示；该信息来自 `ControlResponse.sensorInputStatus`。

## 启动

```bash
java --add-modules jdk.httpserver -cp target/classes com.spacecomfort.control.web.ControlWebServer
```

默认地址为 `http://localhost:8093/`。可附加端口参数，例如 `ControlWebServer 8098`。

网站为纯 Java 服务端渲染，不依赖 Node.js、浏览器端 JavaScript 或网络资源，便于在内网演示和本地集成验证。

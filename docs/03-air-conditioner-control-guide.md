# 基于校准 PMV 的空调温度控制方案与使用说明

## 1. 方案概览

### 1.1 任务目标

本方案面向办公和会议空间的自动空调设定温度控制，目标是在不同实时环境和运行工况下，让空调温度调节同时具备三点：

1. **舒适可控**：舒适模式优先使人员处于接近热中性的环境。
2. **节能有边界**：平衡和节能模式在可解释的热感觉范围内，分别向制冷侧偏暖、制热侧偏凉运行，避免无边界节能。
3. **控制可落地**：系统读取室内温度、湿度、空气流速、空调制冷/制热状态、当前模式和当前设定温度，即可输出“保持”或“调整到多少度”的明确指令。默认按室内实测温度判断，也可切换为按空调设定温度判断。

这里的“模式”是上层策略给出的运行目标，而不是由 PMV 自行推断：

| 控制模式 | 控制目标 | 制冷工况方向 | 制热工况方向 |
|---|---|---|---|
| 舒适 | 优先热舒适 | 回到热中性 | 回到热中性 |
| 平衡 | 舒适与能耗兼顾 | 允许略偏暖 | 允许略偏凉 |
| 节能 | 在保护边界内进一步节能 | 允许偏暖 | 允许偏凉 |

### 1.2 整体控制框架

```mermaid
flowchart LR
    A["实时环境感知<br/>室内温度、湿度、空气流速"] --> D["校准 PMV 计算引擎"]
    B["空调运行状态<br/>制冷或制热"] --> C["选择对应工况参数"]
    C --> D
    E["上层控制策略<br/>舒适、平衡或节能"] --> F["选择固定经验 PMV 区间<br/>与目标 PMV"]
    D --> G["枚举各模式温度段<br/>计算室温与设定温度 PMV/PPD"]
    F --> G
    H["当前空调设定温度"] --> G
    X["PMV 判断温度来源<br/>默认室温，可选设定温度"] --> G
    G --> I{"所选温度的 PMV 是否落入<br/>当前模式区间"}
    I -->|是| J["保持温度"]
    I -->|否| K["反算目标 PMV 对应温度<br/>并在设备边界内下发"]
```

### 1.3 为什么以 PMV/PPD 作为控制依据

PMV（Predicted Mean Vote，预计平均热感觉）用于描述人群对热环境的平均冷热感觉，取值通常在 `-3`（冷）到 `+3`（热）之间，`0` 表示热中性；PPD（Predicted Percentage of Dissatisfied，预计不满意率）则表示预计感到过冷或过热的人群比例。二者把温度、湿度、风速、辐射温度、活动水平和着装等影响因素统一到同一套热舒适评价框架中，因此比只使用“室温是否达到某个固定值”更适合作为自动控制的判断依据。

按照 GB/T 33658—2025 和 PMV 热平衡框架，计算 PMV 需要以下六类输入；PPD 则由计算得到的 PMV 进一步换算得到：

| PMV 输入 | 符号 | 含义 | 本方案中的来源 |
|---|---|---|---|
| 空气温度 | `Ta` | 人体周围空气的温度，是影响对流散热的核心变量 | 计算温度段时逐点枚举；控制判断默认使用当前室内温度，也可切换为空调设定温度 |
| 平均辐射温度 | `Tr` | 周围墙面、玻璃、设备等辐射环境对人体换热的等效温度 | 现场通常难以实时测量，采用 `Tr = Ta + delta_tr` 的校准近似 |
| 空气流速 | `v` | 人体周围有效空气流动速度，影响对流散热和蒸发散热 | 室内风速传感器读取后，按工况系数换算为有效风速 |
| 相对湿度 | `RH` | 空气水汽含量的相对水平，参与计算水蒸气分压 | 室内湿度传感器实时读取 |
| 代谢率 | `met` | 人体活动产生的代谢热强度；办公静坐通常接近 `1.2 met` | 按制冷/制热工况使用离线校准后的有效代谢率 |
| 服装热阻 | `clo` | 服装对人体散热的阻碍程度，数值越大保温性越强 | 按制冷/制热工况使用离线校准后的代表服装热阻 |

其中，实时控制每周期直接变化的输入是室内温度、湿度、风速和当前设定温度；温度来源变量决定室内温度或设定温度中的哪一个参与本周期控制判断。`Tr`、`met`、`clo` 则作为经工况校准的模型参数使用。

PMV 采用七点热感觉量表，和 GB/T 33658—2025 中的定义一致：

```mermaid
flowchart LR
    N3["-3<br/>冷"] --- N2["-2<br/>凉"] --- N1["-1<br/>稍凉"] --- Z["0<br/>适中 / 热中性"] --- P1["+1<br/>稍暖"] --- P2["+2<br/>暖"] --- P3["+3<br/>热"]
    classDef cold fill:#e5f1fb,stroke:#4b86b4,color:#17324d
    classDef neutral fill:#e8f6ef,stroke:#21865a,color:#174b33
    classDef warm fill:#fff0df,stroke:#d1842d,color:#713d08
    class N3,N2,N1 cold
    class Z neutral
    class P1,P2,P3 warm
```

PMV 和 PPD 的分工需要同时理解：

```mermaid
flowchart LR
    A["PMV<br/>判断冷热方向与程度"] --> C["控制判断"]
    B["PPD<br/>判断热不满意风险"] --> C
    C --> D["PMV 在模式区间内<br/>保持当前设定"]
    C --> E["PMV 超出模式区间<br/>调至目标 PMV 温度"]
```

- **PMV 决定方向**：负值表示偏冷，正值表示偏暖。因此制冷工况的节能目标取正 PMV，制热工况的节能目标取负 PMV。
- **PPD 决定风险大小**：PPD 只关心距离热中性有多远，不区分偏冷还是偏暖。它在 `PMV=0` 附近最低，随着 `|PMV|` 增大而上升。

GB/T 33658—2025 给出的 PMV-PPD 关系为：

```text
PPD = 100 - 95 × exp(-0.03353 × PMV^4 - 0.2179 × PMV^2)
```

| PMV | `-2.0` | `-1.0` | `-0.5` | `0.0` | `+0.5` | `+1.0` | `+2.0` |
|---:|---:|---:|---:|---:|---:|---:|---:|
| 热感觉 | 凉 | 稍凉 | 略偏凉 | 适中 | 略偏暖 | 稍暖 | 暖 |
| PPD（约） | `77%` | `26%` | `10%` | `5%` | `10%` | `26%` | `77%` |

因此，本方案以 PMV 作为“是否偏离当前模式”的主判定量，以 PPD 作为“热不满意风险”的解释和记录量：舒适模式围绕 `PMV=0`，平衡与节能模式则在保证边界可解释的前提下，分别向对应工况的节能侧移动。

采用 PMV/PPD 也有明确的标准依据：

- **GB/T 33658—2025《室内人体热舒适环境要求与评价方法》**适用于日常工作和生活的中等热条件下室内热环境设计与评价，并明确可用于房间空气调节系统的热舒适性评价。
- 该标准规范性引用 **ISO 7730**，将 PMV/PPD 作为热舒适分析与评价方法；标准定义 PMV 为基于七点热感觉量表的大样本人群平均热感觉，PPD 为预计感到太冷或太热的不满意人群百分比。
- 标准给出室内环境宜满足 `PMV ∈ (-1, +1)`，对应 `PPD ≤ 25%`；同时在办公室等坐姿活动场景中明确以温度、湿度、风速、代谢率和服装热阻等参数计算 PMV。

### 1.4 为什么不直接照搬原始 PMV 参数

标准 PMV 模型是稳定、可解释的物理热平衡框架，但直接把通用默认输入用于实际控制，会遇到以下差异：

| 直接使用默认 PMV 的问题 | 对空调控制的影响 | 本方案的处理 |
|---|---|---|
| 平均辐射温度通常没有实时传感器 | PMV 计算会出现系统性偏差 | 用空气温度加校准偏移近似辐射温度 |
| 着装热阻和代谢率因季节、工况与人员而变化 | 同一温度下的预测热感觉可能偏离实际 | 分制冷、制热工况设置代表参数 |
| 原始风速与人体实际受风并不完全一致 | 高低风速下的温度推荐可能不稳定 | 对传感器风速使用校准换算系数 |
| 中国人群与通用模型样本存在偏好差异 | 推荐温度可能与本地体验不完全一致 | 使用中国热舒适数据集进行离线校准 |

校准的目标不是推翻 PMV/PPD，而是让其更适合本项目的中国办公/会议空间工况。最终得到两套可部署的制冷、制热参数；温度段可随实时湿度和风速变化，同时保留 `PMV=0` 对应最低 PPD 的清晰解释，也避免把舒适区间任意平移后 PPD 难以解释的问题。

### 1.5 最终技术路线

最终采用“**固定经验 PMV 阈值 + 制冷/制热分工况参数校准**”路线：模式区间保持固定且可解释，只有 PMV 计算参数按工况不同而变化。

控制的核心原则是：

1. 由实时湿度、空气流速和当前工况计算当前模式对应的温度段。
2. 根据温度来源变量，将当前室内温度（默认）或当前空调设定温度代入同一 PMV 模型，得到判定 PMV 与 PPD。
3. 若判定 PMV 已落在该模式 PMV 区间内，则保持设定不变。
4. 若未落入，则把设定温度调到该模式的目标 PMV 对应温度。

固定经验 PMV 区间如下：

| 模式 | 制冷工况 PMV 区间 | 制热工况 PMV 区间 | 含义 |
|---|---:|---:|---|
| 舒适 | `[-0.5, 0.5]` | `[-0.5, 0.5]` | 接近热中性、优先保证舒适 |
| 平衡 | `[-1.0, 1.0]` | `[-1.0, 1.0]` | 在可接受热感觉内兼顾能耗 |
| 节能 | `[1.0, 2.0]` | `[-2.0, -1.0]` | 制冷侧允许偏暖；制热侧允许偏凉 |

## 2. 空调温度控制流程

```mermaid
flowchart TD
    A["开始一次温度控制周期"] --> B["读取室内传感器<br/>室内温度 Ta、相对湿度 RH、空气流速 v"]
    B --> B1{"湿度与风速读数是否有效"}
    B1 -->|是| C["使用传感器实测值"]
    B1 -->|否| C1["缺失项使用默认值<br/>RH 50%，风速 0.10 m/s<br/>并记录降级状态"]
    C --> C2["从空调设置读取工况"]
    C1 --> C2
    C2 --> D{"当前为制冷还是制热"}
    D -->|制冷| E1["加载制冷 PMV 参数<br/>和制冷模式阈值"]
    D -->|制热| E2["加载制热 PMV 参数<br/>和制热模式阈值"]
    E1 --> F["从控制系统读取当前模式<br/>舒适、平衡或节能"]
    E2 --> F
    F --> G["基于 RH、v、工况参数<br/>枚举温度并计算 PMV"]
    G --> H["得到当前模式温度段<br/>及该模式 PMV 区间"]
    H --> I["读取当前空调设定温度与来源变量<br/>默认室温，可选空调设定温度"]
    I --> J["以所选温度计算判定 PMV 与 PPD"]
    J --> K{"判定 PMV 是否在<br/>当前模式 PMV 区间内"}
    K -->|是| L["保持当前设定温度<br/>记录 PMV、PPD 与控制结果"]
    K -->|否| M["根据当前模式和工况<br/>确定目标 PMV"]
    M --> N["反算目标 PMV 对应温度 Ttarget"]
    N --> O["按设备边界限幅<br/>写入新的空调设定温度"]
    O --> P["记录调整方向、目标温度<br/>PMV、PPD 与原因"]
    L --> Q["等待下一控制周期"]
    P --> Q
```

## 3. 控制步骤与使用说明

### 步骤 1：获取实时环境输入

每个控制周期读取：

| 输入 | 来源 | 用途 |
|---|---|---|
| 当前室内温度 `Ta` | 室内环境传感器 | 默认作为控制判断的 PMV 计算温度 |
| 相对湿度 `RH` | 室内环境传感器 | 计算水蒸气分压和 PMV |
| 空气流速 `v` | 室内环境传感器 | 计算有效空气流速 |
| 当前空调设定温度 `Tset` | 空调控制系统 | 作为现有设备设定记录；选择设定温度判定时参与 PMV 计算 |
| PMV 判断温度来源 | 控制配置 | `INDOOR_TEMPERATURE`（默认）或 `AIR_CONDITIONER_SETPOINT` |
| 空调工况 | 空调控制系统 | 选择制冷或制热 PMV 参数及节能方向 |
| 当前控制模式 | 上层策略/控制系统 | 选择舒适、平衡或节能模式 |

湿度与风速采用可降级策略：读数有效时使用实测值；读取不到、返回非数值或超出物理范围时，分别使用 `RH=50%`、`v=0.10 m/s` 继续完成本周期计算，同时在响应和日志中记录默认值回退状态。该策略用于避免单个环境传感器短时故障导致控制链路完全中断，不代表可以长期忽略传感器故障。

| 传感器输入 | 有效条件 | 无效时默认值 |
|---|---|---:|
| 相对湿度 | 有限数值且位于 `0%–100%` | `50%` |
| 空气流速 | 有限数值且不小于 `0 m/s` | `0.10 m/s` |

室内温度、空调设定温度及设备上下限仍是不可缺失输入；这些输入无效时控制器会拒绝本次请求，而不会静默使用默认值。

### 步骤 2：确定制冷或制热工况

工况应以空调控制系统的实际运行状态为准，而不是依赖季节判断：

- `cooling`：压缩机制冷、冷水阀制冷或其他明确的制冷状态。
- `heating`：热泵制热、热水阀制热、电加热或其他明确的制热状态。
- 非制冷且非制热：本方案不下发温度调整，或交由自然通风/待机策略处理。

### 步骤 3：加载工况 PMV 参数

PMV 采用 Fanger PMV 框架，辐射温度无法直接获得时按下式近似：

```text
Tr = Ta + delta_tr
v_effective = clip(v × air_speed_scale, 0.02, 0.80)
PMV = FangerPMV(Ta, Tr, v_effective, RH, met_eff, clo)
```

当前最终路线使用“固定经验阈值、只优化 PMV 参数”实验得到的个人级工况参数，作为初始部署配置：

| 参数 | 制冷 | 制热 | 说明 |
|---|---:|---:|---|
| `clo` | `0.35` | `0.90` | 工况代表服装热阻 |
| `met_eff` | `1.3306` | `1.3310` | 有效代谢率 |
| `delta_tr` | `-0.9544°C` | `-0.9521°C` | 辐射温度相对空气温度偏移 |
| `air_speed_scale` | `0.5767` | `1.5954` | 传感器风速到有效风速的校准系数 |

这些值是初始校准参数，应作为版本化配置保存；后续可用本空间反馈数据重新校准，但在线控制中不应自动频繁改写。

### 步骤 4：计算当前模式温度段

在其他输入固定时，枚举空气温度，例如默认 `16.0–32.0°C`、步长 `0.1°C`：

1. 对每个候选温度计算饱和水蒸气压和当前水蒸气分压。
2. 使用该候选温度作为 `Ta`，并计算相应 `Tr`、有效风速和 PMV。
3. 筛选 PMV 落在当前模式固定经验区间内的温度点。
4. 将连续温度点合并为温度段。

温度段是对实时湿度、风速和当前工况参数的响应结果。因此湿度、风速变化后，应重新计算，而不是使用固定的 `24°C` 或 `26°C` 常数。

### 步骤 5：按所选温度来源判断是否需要调整

先选择判定温度：

```text
decision_temperature =
  indoor_temperature                  当 source = INDOOR_TEMPERATURE（默认）
  current_air_conditioner_setpoint    当 source = AIR_CONDITIONER_SETPOINT

PMVdecision = PMV(decision_temperature, RH, v, 工况参数)
PPDdecision = PPD(PMVdecision)
```

判断规则：

```text
若 PMVdecision 落入当前模式的 PMV 区间：
    不调整空调设定温度
否则：
    调整到当前模式的目标 PMV 对应温度
```

默认使用室内实测温度，因为它更直接反映人员当前所处热环境。设定温度判定方式用于兼容只能读取设备设定值、暂时没有可靠室温数据的系统。两种方式都会同时返回室温 PMV 和设定温度 PMV，便于诊断，但只有 `decisionPmv` 决定 `shouldAdjust`。

`PPDdecision` 用于记录和解释热不满意风险：PMV 越接近 `0`，PPD 越低。当前路线不单独用 PPD 触发调温，而是使用 PMV 模式区间决定是否调整。

### 步骤 6：计算模式目标温度

当需要调整时，先按工况和当前控制模式选择目标 PMV：

| 当前模式 | 制冷目标 PMV | 制热目标 PMV | 控制意图 |
|---|---:|---:|---|
| 舒适 | `0.0` | `0.0` | 回到热中性 |
| 平衡 | `+0.5` | `-0.5` | 在可接受范围内向节能侧轻微移动 |
| 节能 | `+1.0` | `-1.0` | 向节能侧进一步移动 |

然后在相同实时 `RH`、`v` 和工况参数下求解：

```text
PMV(Ttarget) = PMVtarget
```

推荐实现：继续使用 `0.1°C` 枚举，并对相邻两点做线性插值，获得精度更高的 `Ttarget`。若目标 PMV 未在设备允许温度范围内出现，则取距离目标 PMV 最近的边界温度，并记录“目标受设备边界限制”。

### 步骤 7：下发设定温度

将 `Ttarget` 限制在设备和管理策略允许范围内后下发。例如：

```text
Tcommand = clamp(Ttarget, equipment_min_setpoint, equipment_max_setpoint)
airConditioner.setSetpoint(Tcommand)
```

当前实现中，`shouldAdjust=true` 时直接把空调设定温度写为 `recommendedSetpointC`；`shouldAdjust=false` 时不改写设定温度。设备侧的渐进调节、死区和下发保护不属于本版控制器范围。

## 4. 代表性温度示例

仅用于说明计算结果，非固定控制值。使用统一输入 `RH=50%`、原始风速 `0.10 m/s` 时：

| 工况 | 舒适温度段 | 平衡温度段 | 节能温度段 | PMV=0 目标温度 |
|---|---|---|---|---:|
| 制冷 | `23.6–26.7°C` | `22.0–28.3°C` | `28.4–31.7°C` | `25.16°C` |
| 制热 | `19.7–24.3°C` | `17.4–26.6°C` | `16.0–17.3°C` | `22.05°C` |

实时湿度和风速变化时，上表温度段与目标温度会随之重新计算。例如风速升高会增强散热，使达到相同 PMV 所需的空气温度上升。

## 5. 系统接口建议

### 输入对象

```json
{
  "indoorAirTemperatureC": 26.0,
  "relativeHumidityPercent": 50.0,
  "airSpeedMps": 0.10,
  "airConditioningContext": "cooling",
  "controlMode": "comfort",
  "decisionTemperatureSource": "indoor_temperature",
  "currentSetpointCelsius": 26.0,
  "equipmentMinSetpointCelsius": 16.0,
  "equipmentMaxSetpointCelsius": 32.0
}
```

### 输出对象

```json
{
  "shouldAdjust": true,
  "decisionTemperatureSource": "indoor_temperature",
  "decisionTemperatureCelsius": 26.0,
  "decisionPmv": 0.26,
  "decisionPpdPercent": 6.4,
  "sensorInputStatus": {
    "relativeHumidityPercent": 50.0,
    "airSpeedMps": 0.10,
    "relativeHumidityDefaulted": false,
    "airSpeedDefaulted": false
  },
  "modePmvInterval": [-0.5, 0.5],
  "modeTemperatureRangesCelsius": [[23.6, 26.7]],
  "targetPmv": 0.0,
  "targetSetpointCelsius": 25.2,
  "commandSetpointCelsius": 25.2,
  "reason": "current_pmv_outside_mode_interval"
}
```

## 6. 使用边界与参考依据

- 本文档只覆盖空调制冷/制热下的温度设定控制，不覆盖自然通风、设备待机、空气质量、照明或人员占用策略。
- 本模型评价的是整体热平衡。高风速条件还应结合 DR 吹风风险或风速上限处理。
- 固定经验 PMV 区间保留了 PMV=0 与 PPD 最低的物理解释；不采用区间整体偏移的联合优化阈值作为最终运行规则。

### 参考依据

1. GB/T 33658—2025《室内人体热舒适环境要求与评价方法》：适用范围、PMV/PPD 定义、`PMV (-1,+1)` 与 `PPD≤25%` 的评价要求，以及办公室等坐姿活动场景的 PMV 计算说明。
2. GB/T 18049—2017《热环境的人类工效学 通过计算 PMV 和 PPD 指数与局部热舒适准则对热舒适进行分析测定与解释》：PMV/PPD 热舒适计算方法。
3. ISO 7730：PMV/PPD 指数与局部热舒适准则的国际标准基础。

## 7. Java 部署代码说明与接入指南

本节对应项目中的 `src/main/java/com/spacecomfort/control/deployment/` 包。上文第 5 节的 JSON 是面向系统对接的概念示意；实际 Java 接口以 `ControlRequest` 和 `ControlResponse` 两个 record 为准。

### 7.1 包内类职责

| 类 | 作用 | 集成方是否需要直接使用 |
|---|---|---|
| `PmvTemperatureControlService` | **唯一控制入口**。接收实时请求，选择工况参数，计算 PMV/PPD、三种模式温度段与“保持/调整”决策。 | 是 |
| `ControlRequest` | 本控制周期的输入对象，包含工况、模式、实测环境、当前设定温度和设备边界；`validate()` 负责校验。 | 是 |
| `ControlResponse` | 本控制周期的输出对象，包含 PMV/PPD、模式温度段、建议设定温度、是否调整及原因。 | 是 |
| `HvacContext` | 枚举 `COOLING` / `HEATING`，同时定义平衡、节能模式目标 PMV 的冷热方向。 | 是 |
| `ControlMode` | 枚举 `COMFORT` / `BALANCE` / `ENERGY`。 | 是 |
| `PmvDecisionTemperatureSource` | 枚举 `INDOOR_TEMPERATURE` / `AIR_CONDITIONER_SETPOINT`，控制判定 PMV 采用室温还是空调设定温度。 | 是 |
| `TunedPmvParameters` | 固化制冷、制热两套离线校准参数；由服务按工况读取。 | 通常否 |
| `ModeRange` | 一个模式的 PMV 边界、枚举温度边界、目标 PMV 和目标温度。 | 读取结果时使用 |
| `ControlDemoMain` | 可直接运行的命令行演示，不接设备。 | 验证时使用 |

底层 `core/PmvCalculator` 和 `core/PmvResult` 为 PMV/PPD 计算实现；业务系统不必直接调用它们，应统一经 `PmvTemperatureControlService` 取得控制结果。

### 7.2 实际输入与输出字段

`ControlRequest` 的构造顺序如下：

```java
new ControlRequest(
    HvacContext context,             // 当前空调工况：COOLING 或 HEATING
    ControlMode mode,                // 当前策略模式：COMFORT / BALANCE / ENERGY
    PmvDecisionTemperatureSource decisionTemperatureSource,
                                     // PMV 判断温度来源；推荐并默认使用室内温度
    double indoorAirTemperatureC,    // 当前实测室温
    double relativeHumidityPercent,  // 当前相对湿度；读取失败时传 Double.NaN
    double airSpeedMps,              // 当前空气流速；读取失败时传 Double.NaN
    double currentSetpointC,         // 当前空调设定温度
    double minimumSetpointC,         // 设备允许下限
    double maximumSetpointC          // 设备允许上限
)
```

若不传 `decisionTemperatureSource`，可继续使用原八参数构造方法；它会自动填入 `INDOOR_TEMPERATURE`。需要切换为空调设定温度判断时，使用上述九参数构造方法并传入 `AIR_CONDITIONER_SETPOINT`。

传感器网关读取不到湿度或风速时，应将对应参数传为 `Double.NaN`。控制器也会把无穷值、`RH<0`、`RH>100` 和负风速识别为无效读数。随后由统一服务分别回退到 `ControlRequest.DEFAULT_RELATIVE_HUMIDITY_PERCENT`（`50%`）和 `ControlRequest.DEFAULT_AIR_SPEED_MPS`（`0.10 m/s`），调用方不需要在多个入口重复编写默认逻辑。

`ControlResponse` 是一次控制周期的完整输出。它不只返回“是否调温”，还返回本次计算的热舒适状态、三个模式的温度段和可审计的决策依据。字段可按下面五类使用。

| 输出类别 | 字段 | 返回内容 | 系统侧使用方式 |
|---|---|---|---|
| 控制结论 | `shouldAdjust` | `true` 表示所选判定温度的 PMV 已落在当前模式区间外；`false` 表示可保持。 | **设备下发的唯一开关**。为 `true` 时直接把空调设置为 `recommendedSetpointC`。 |
| 控制结论 | `recommendedSetpointC` | 当前模式目标 PMV 对应的枚举温度，单位为摄氏度。 | `shouldAdjust=true` 时直接作为新的空调设定温度下发。 |
| 控制结论 | `decisionReason` | 面向调用方的中文结论，会明确本次使用室温还是空调设定温度判断。 | 用于网页、运维日志、告警说明和人工审核；不可代替 `shouldAdjust` 进行程序判断。 |
| 判定依据 | `decisionTemperatureSource` | 本次实际采用的判定温度来源。 | 用于确认配置是否按预期生效。 |
| 判定依据 | `decisionTemperatureC` | 本次代入 PMV 模型并决定是否调温的温度，单位为摄氏度。 | 作为控制审计中的关键输入。 |
| 判定依据 | `decisionPmv` | 判定温度对应的 `PmvResult`。 | 其中 `pmv` 是 `shouldAdjust` 的直接判断依据，`ppd` 用于解释热不满意风险。 |
| 传感器降级 | `sensorInputStatus` | 返回实际参与计算的 `relativeHumidityPercent`、`airSpeedMps`，以及两个读数各自的 `...Defaulted` 标志。 | 计算和审计均以这里的实际采用值为准；任一标志为 `true` 时记录传感器告警，并安排检修。 |
| 当前热状态 | `currentSetpointPmv` | 当前**空调设定温度**对应的 `PmvResult`。 | 始终返回；选择 `AIR_CONDITIONER_SETPOINT` 时与 `decisionPmv` 相同，否则用于对照诊断。 |
| 当前热状态 | `currentIndoorPmv` | 当前**实测室温**对应的 `PmvResult`。 | 始终返回；默认选择 `INDOOR_TEMPERATURE` 时与 `decisionPmv` 相同。 |
| 当前模式范围 | `activeModeRange` | 当前请求模式的 `ModeRange`，包含 PMV 下/上限、可用温度下/上限、目标 PMV、目标温度。 | 页面主展示对象；`targetTemperatureC()` 与 `recommendedSetpointC` 相同，可解释“为什么建议调到该温度”。 |
| 全部模式范围 | `allModeRanges` | 同一实时湿度、风速和工况下舒适、平衡、节能三种模式的 `ModeRange` 列表。 | 供上层策略预览或网页同时展示三种模式；模式切换后应重新读取对应的 `activeModeRange`。 |
| 本次参数 | `context`、`mode`、`parameters` | 已使用的制冷/制热工况、运行模式，以及本次 `clo`、`met`、`deltaTr`、风速系数。 | 写入审计记录，保证之后可以还原“本次决策使用了哪套校准参数”。 |

其中 `PmvResult` 与 `ModeRange` 的内部字段如下：

| 输出对象 | 内部字段 | 含义 |
|---|---|---|
| `PmvResult` | `pmv` | 预测平均热感觉。`0` 为热中性，负值偏冷、正值偏暖。 |
| `PmvResult` | `ppd` | 预测不满意率，单位 `%`。用于解释当前热不满意风险；它不会单独决定模式或是否调温。 |
| `PmvResult` | `waterVaporPressurePa` | 本次按温度和相对湿度计算得到的水蒸气分压，单位 Pa。主要用于计算溯源和问题诊断。 |
| `ModeRange` | `minimumPmv` / `maximumPmv` | 当前模式允许的 PMV 包含边界。例如舒适模式为 `[-0.5, 0.5]`。 |
| `ModeRange` | `minimumTemperatureC` / `maximumTemperatureC` | 在设备允许设定范围内、以 `0.1°C` 枚举后命中该 PMV 区间的温度段。 |
| `ModeRange` | `targetPmv` / `targetTemperatureC` | 当前模式的目标 PMV 与其对应温度；后者即控制器的推荐目标温度。 |

典型的消费顺序为：读取 `shouldAdjust` 判断是否需要动作；若需要动作，直接将 `recommendedSetpointC` 写为空调设定温度；同时将 `decisionTemperatureSource`、`decisionPmv`、`activeModeRange`、`parameters` 和 `decisionReason` 写入页面与审计日志。

注意：`recommendedSetpointC` 始终会返回目标温度，即使 `shouldAdjust=false`；因此必须以 `shouldAdjust` 决定是否实际改写设备设定。

### 7.3 最小调用示例

在业务控制周期中，读取设备和传感器数据后可按下列方式调用：

```java
import com.spacecomfort.control.deployment.ControlMode;
import com.spacecomfort.control.deployment.ControlRequest;
import com.spacecomfort.control.deployment.ControlResponse;
import com.spacecomfort.control.deployment.HvacContext;
import com.spacecomfort.control.deployment.PmvDecisionTemperatureSource;
import com.spacecomfort.control.deployment.PmvTemperatureControlService;

PmvTemperatureControlService service = new PmvTemperatureControlService();

double humidity = humiditySensor.read().orElse(Double.NaN);
double airSpeed = airSpeedSensor.read().orElse(Double.NaN);

ControlRequest request = new ControlRequest(
        HvacContext.COOLING,
        ControlMode.COMFORT,
        PmvDecisionTemperatureSource.INDOOR_TEMPERATURE, // 默认推荐：按室温判断
        26.0,  // 当前实测室温
        humidity, // RH；读取失败时由控制器回退到 50%
        airSpeed, // 风速；读取失败时由控制器回退到 0.10 m/s
        27.0,  // 当前空调设定温度
        16.0,  // 设备最小设定温度
        32.0); // 设备最大设定温度

ControlResponse response = service.evaluate(request);

if (response.shouldAdjust()) {
    airConditionerGateway.setSetpoint(response.recommendedSetpointC());
}

SensorInputStatus sensorStatus = response.sensorInputStatus();
if (sensorStatus.usedAnyDefault()) {
    sensorAlarmGateway.report(sensorStatus.fallbackDescription());
}

// 记录 response.decisionPmv()、response.activeModeRange() 与 response.decisionReason()
```

以该示例参数实际运行 `ControlDemoMain` 的输出为：

```text
Decision source INDOOR_TEMPERATURE, temperature 26.0 C
Decision PMV 0.26, PPD 6.4%
Comfort range 23.6-26.7 C, target 25.2 C
当前室内温度的 PMV 已在舒适模式区间内，保持当前空调设定。
```

这意味着默认来源使用当前室温 `26.0°C`，其 PMV 仍在舒适区间内，所以即使空调设定温度为 `27.0°C`，本周期也不调整。若把来源切换为 `AIR_CONDITIONER_SETPOINT`，同一请求将按 `27.0°C` 的 PMV 判断，并可能给出不同结论。

### 7.4 编译与本地验证

在项目根目录执行：

```bash
mkdir -p target/classes
javac --release 17 --add-modules jdk.httpserver -encoding UTF-8 \
  -d target/classes $(find src/main/java -name '*.java' | sort)

java -cp target/classes com.spacecomfort.control.deployment.ControlDemoMain
```

`ControlDemoMain` 不启动网站、不连接空调设备，只验证“构造请求 -> 调用服务 -> 输出决策”的完整链路。实际集成时，将示例中的固定数值替换为传感器、空调状态机和设备网关读到的实时值即可。

### 7.5 推荐的控制周期接入方式

```mermaid
flowchart LR
    A["传感器与设备网关"] --> B["组装 ControlRequest"]
    B --> C["PmvTemperatureControlService.evaluate"]
    C --> D{"shouldAdjust"}
    D -- 否 --> E["记录 PMV/PPD 与保持原因"]
    D -- 是 --> G["直接将 recommendedSetpointC\n写入空调设定温度"]
    G --> H["记录新设定与决策原因"]
```

建议让应用启动时创建一个 `PmvTemperatureControlService` 实例并在后续周期复用。该服务没有可变的业务状态，适合被定时任务或消息消费线程调用。当前版本在 `shouldAdjust=true` 时直接下发推荐设定温度，未在控制器内实现渐进调节策略。

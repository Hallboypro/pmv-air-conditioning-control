package com.spacecomfort.control.web;

import com.spacecomfort.control.deployment.ControlMode;
import com.spacecomfort.control.deployment.ControlRequest;
import com.spacecomfort.control.deployment.ControlResponse;
import com.spacecomfort.control.deployment.HvacContext;
import com.spacecomfort.control.deployment.ModeRange;
import com.spacecomfort.control.deployment.PmvDecisionTemperatureSource;
import com.spacecomfort.control.deployment.PmvTemperatureControlService;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 部署 PMV 控制器的本地服务端渲染可视化界面。
 * 不需要 JavaScript 或外部 Web 框架；浏览器表单输入由 {@link PmvTemperatureControlService}
 * 处理后直接回显为控制过程与结果。
 */
public final class ControlWebServer {
    private static final int DEFAULT_PORT = 8093;
    private final PmvTemperatureControlService service = new PmvTemperatureControlService();

    /**
     * 启动本地控制网站。
     *
     * @param args 可选的第一个参数为监听端口，默认 8093
     * @throws IOException 端口无法打开时抛出
     */
    public static void main(String[] args) throws IOException {
        int port = args.length == 0 ? DEFAULT_PORT : Integer.parseInt(args[0]);
        ControlWebServer application = new ControlWebServer();
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", port), 0);
        server.createContext("/", application::handle);
        server.start();
        System.out.println("PMV 控制网站已启动: http://localhost:" + port + "/");
    }

    private void handle(HttpExchange exchange) throws IOException {
        if (!exchange.getRequestMethod().equalsIgnoreCase("GET")) {
            exchange.sendResponseHeaders(405, -1);
            return;
        }
        Map<String, String> values = query(exchange.getRequestURI().getRawQuery());
        try {
            ControlRequest request = request(values);
            ControlResponse response = service.evaluate(request);
            writeHtml(exchange, 200, render(request, response, null));
        } catch (IllegalArgumentException | IllegalStateException error) {
            ControlRequest fallback = defaultRequest();
            ControlResponse response = service.evaluate(fallback);
            writeHtml(exchange, 400, render(fallback, response, error.getMessage()));
        }
    }

    private ControlRequest request(Map<String, String> values) {
        if (values.isEmpty()) {
            return defaultRequest();
        }
        return new ControlRequest(
                enumValue(values, "context", HvacContext.COOLING),
                enumValue(values, "mode", ControlMode.COMFORT),
                enumValue(values, "decisionSource", PmvDecisionTemperatureSource.INDOOR_TEMPERATURE),
                number(values, "indoorTemperature", 26.0),
                sensorNumber(values, "humidity"),
                sensorNumber(values, "airSpeed"),
                number(values, "setpoint", 27.0),
                number(values, "minSetpoint", 16.0),
                number(values, "maxSetpoint", 32.0));
    }

    private ControlRequest defaultRequest() {
        return new ControlRequest(HvacContext.COOLING, ControlMode.COMFORT, 26.0, 50.0, 0.10, 27.0, 16.0, 32.0);
    }

    private String render(ControlRequest request, ControlResponse response, String error) {
        String decisionClass = response.shouldAdjust() ? "adjust" : "keep";
        String decisionTitle = response.shouldAdjust() ? "建议调整空调温度" : "当前空调设定可保持";
        String adjustment = response.shouldAdjust()
                ? String.format("建议设为 %.1f°C", response.recommendedSetpointC())
                : String.format("维持 %.1f°C", request.currentSetpointC());
        return """
                <!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
                <meta name="viewport" content="width=device-width,initial-scale=1">
                <title>PMV 空调温度控制台</title><style>%s</style></head><body>
                <main><aside><p class="eyebrow">PMV CONTROL</p><h1>空调温度控制台</h1>
                <p class="muted">基于制冷/制热工况校准参数、固定经验 PMV 区间与实时湿度、风速的本地控制界面。</p>
                %s%s
                <form method="get"><section><h2>控制状态</h2>%s%s%s</section>
                <section><h2>实时输入</h2>%s%s%s%s</section>
                <section><h2>设备边界</h2>%s%s</section><button type="submit">重新计算</button></form></aside>
                <section class="content"><div class="decision %s"><p>%s</p><h2>%s</h2><span>%s</span></div>
                <div class="metrics"><article><p>%s判定 PMV</p><strong>%.2f</strong><small>PPD %.1f%% · %.1f°C</small></article>
                <article><p>室内温度 PMV</p><strong>%.2f</strong><small>PPD %.1f%%</small></article>
                <article><p>空调设定温度 PMV</p><strong>%.2f</strong><small>PPD %.1f%%</small></article>
                <article><p>有效 clo</p><strong>%.2f</strong><small>met %.4f · 有效风速 %.2f m/s</small></article></div>
                <section class="panel"><p class="eyebrow">MODE RANGES</p><h2>当前输入下的模式温度段</h2><div class="ranges">%s</div></section>
                <section class="panel"><p class="eyebrow">CONTROL TRACE</p><h2>本次控制流程</h2><ol>
                <li>识别为 <b>%s</b> 工况，使用对应的离线校准参数。</li>
                <li>以当前湿度 %.0f%%、测得风速 %.2f m/s 枚举设备允许温度。</li>
                <li>选择%s作为判定来源，其温度 %.1f°C、PMV %.2f。</li>
                <li>判断该 PMV 是否落入%s模式区间。</li>
                <li>%s</li></ol></section></section></main></body></html>
                """.formatted(
                CSS,
                error == null ? "" : "<div class=\"error\">输入未被接受：" + escape(error) + "</div>",
                response.sensorInputStatus().usedAnyDefault()
                        ? "<div class=\"fallback\">" + escape(response.sensorInputStatus().fallbackDescription()) + "</div>"
                        : "",
                select("context", "空调工况", request.context().name(), new String[][]{{"COOLING", "制冷"}, {"HEATING", "制热"}}),
                select("mode", "当前控制模式", request.mode().name(), new String[][]{{"COMFORT", "舒适"}, {"BALANCE", "平衡"}, {"ENERGY", "节能"}}),
                select("decisionSource", "PMV 判断温度", request.decisionTemperatureSource().name(),
                        new String[][]{{"INDOOR_TEMPERATURE", "室内温度（默认）"}, {"AIR_CONDITIONER_SETPOINT", "空调设定温度"}}),
                input("indoorTemperature", "当前室内温度", request.indoorAirTemperatureC(), "°C",
                        new NumberRange(10, 40, 0.1)),
                input("humidity", "相对湿度", request.relativeHumidityPercent(), "%",
                        new NumberRange(0, 100, 1)),
                input("airSpeed", "空气流速", request.airSpeedMps(), "m/s",
                        new NumberRange(0, 1, 0.01)),
                input("setpoint", "当前空调设定温度", request.currentSetpointC(), "°C",
                        new NumberRange(10, 40, 0.1)),
                input("minSetpoint", "最小设定温度", request.minimumSetpointC(), "°C",
                        new NumberRange(10, 30, 0.5)),
                input("maxSetpoint", "最大设定温度", request.maximumSetpointC(), "°C",
                        new NumberRange(16, 40, 0.5)),
                decisionClass, decisionTitle, adjustment, response.decisionReason(),
                decisionSourceName(response.decisionTemperatureSource()),
                response.decisionPmv().pmv(), response.decisionPmv().ppd(), response.decisionTemperatureC(),
                response.currentIndoorPmv().pmv(), response.currentIndoorPmv().ppd(),
                response.currentSetpointPmv().pmv(), response.currentSetpointPmv().ppd(),
                response.parameters().clothingClo(), response.parameters().metabolicRateMet(),
                clamp(response.sensorInputStatus().airSpeedMps() * response.parameters().airSpeedScale(), 0.02, 0.80),
                ranges(response), contextName(request.context()), response.sensorInputStatus().relativeHumidityPercent(),
                response.sensorInputStatus().airSpeedMps(),
                decisionSourceName(response.decisionTemperatureSource()), response.decisionTemperatureC(),
                response.decisionPmv().pmv(), modeName(request.mode()), response.decisionReason());
    }

    private String ranges(ControlResponse response) {
        StringBuilder cards = new StringBuilder();
        for (ModeRange range : response.allModeRanges()) {
            boolean active = range.mode() == response.mode();
            cards.append("<article class=\"range ").append(active ? "active" : "").append("\">")
                    .append("<p>").append(modeName(range.mode())).append("</p>")
                    .append("<strong>").append(String.format("%.1f–%.1f°C", range.minimumTemperatureC(), range.maximumTemperatureC())).append("</strong>")
                    .append("<small>PMV %.1f 至 %.1f</small>".formatted(range.minimumPmv(), range.maximumPmv()))
                    .append("<small>目标 PMV %.1f，对应 %.1f°C</small>".formatted(range.targetPmv(), range.targetTemperatureC()))
                    .append("</article>");
        }
        return cards.toString();
    }

    private String input(String name, String label, double value, String unit, NumberRange range) {
        String displayedValue = Double.isFinite(value) ? Double.toString(value) : "";
        return "<label><span>" + label + "</span><div><input type=\"number\" name=\"" + name + "\" value=\""
                + displayedValue + "\" min=\"" + range.minimum() + "\" max=\"" + range.maximum()
                + "\" step=\"" + range.step() + "\"><em>" + unit + "</em></div></label>";
    }

    private String select(String name, String label, String selected, String[][] options) {
        StringBuilder html = new StringBuilder("<label><span>").append(label)
                .append("</span><select name=\"").append(name).append("\">");
        for (String[] option : options) {
            html.append("<option value=\"").append(option[0]).append("\"")
                    .append(option[0].equals(selected) ? " selected" : "").append(">")
                    .append(option[1]).append("</option>");
        }
        return html.append("</select></label>").toString();
    }

    private Map<String, String> query(String rawQuery) {
        Map<String, String> result = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) {
            return result;
        }
        for (String pair : rawQuery.split("&")) {
            String[] keyValue = pair.split("=", 2);
            String key = URLDecoder.decode(keyValue[0], StandardCharsets.UTF_8);
            String value = keyValue.length == 2 ? URLDecoder.decode(keyValue[1], StandardCharsets.UTF_8) : "";
            result.put(key, value);
        }
        return result;
    }

    private <T extends Enum<T>> T enumValue(Map<String, String> values, String key, T fallback) {
        try {
            return Enum.valueOf(fallback.getDeclaringClass(), values.getOrDefault(key, fallback.name()).toUpperCase());
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }

    private double number(Map<String, String> values, String key, double fallback) {
        try {
            return Double.parseDouble(values.getOrDefault(key, Double.toString(fallback)));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /** 将缺失或无法解析的传感器读数标记为 NaN，交给统一控制服务执行默认值回退。 */
    private double sensorNumber(Map<String, String> values, String key) {
        try {
            String value = values.get(key);
            return value == null || value.isBlank() ? Double.NaN : Double.parseDouble(value);
        } catch (NumberFormatException ignored) {
            return Double.NaN;
        }
    }

    private void writeHtml(HttpExchange exchange, int status, String html) throws IOException {
        byte[] body = html.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    private String contextName(HvacContext context) {
        return context == HvacContext.COOLING ? "制冷" : "制热";
    }

    private String modeName(ControlMode mode) {
        return switch (mode) {
            case COMFORT -> "舒适";
            case BALANCE -> "平衡";
            case ENERGY -> "节能";
        };
    }

    private String decisionSourceName(PmvDecisionTemperatureSource source) {
        return switch (source) {
            case INDOOR_TEMPERATURE -> "室内温度";
            case AIR_CONDITIONER_SETPOINT -> "空调设定温度";
        };
    }

    private String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    /** 数字输入控件允许的最小值、最大值和调整步长。 */
    private record NumberRange(double minimum, double maximum, double step) {
    }

    private static final String CSS = """
            *{box-sizing:border-box}body{margin:0;background:#f2f5f2;color:#172422;font:15px/1.5 -apple-system,BlinkMacSystemFont,\"Segoe UI\",sans-serif}
            main{min-height:100vh;display:grid;grid-template-columns:330px minmax(0,1fr)}aside{background:#fff;padding:28px 24px;border-right:1px solid #d9e1dc;position:sticky;top:0;height:100vh;overflow:auto}
            h1{font-size:26px;line-height:1.2;margin:0 0 10px}h2{font-size:18px;margin:0 0 14px}.eyebrow{font-size:11px;font-weight:700;letter-spacing:1.2px;color:#3b7668;margin:0 0 8px}.muted,small{color:#61706b}.content{padding:28px;max-width:1180px;margin:auto;width:100%}
            section{margin:0 0 16px}aside section{border-top:1px solid #e2e9e5;padding-top:16px;margin-top:18px}.decision,.panel,article{background:#fff;border:1px solid #dce6e0;border-radius:8px}.decision{padding:20px 22px}.decision h2{font-size:26px;margin:0}.decision p{font-size:12px;letter-spacing:1px;text-transform:uppercase;margin:0 0 8px}.decision span{display:block;color:#52645d;margin-top:8px}.adjust{border-left:5px solid #d7802f}.keep{border-left:5px solid #31826b}
            .metrics,.ranges{display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:14px;margin:16px 0}.metrics article,.range{padding:16px}.metrics p,.range p{margin:0 0 8px;color:#607069}.metrics strong{font-size:29px;display:block}.metrics small,.range small{display:block;margin-top:4px}.panel{padding:20px;margin-top:16px}.ranges{grid-template-columns:repeat(3,minmax(0,1fr));margin-bottom:0}.range.active{border:2px solid #31826b;background:#f1f8f4}.range strong{font-size:21px;display:block}
            label{display:block;margin:11px 0}label span{display:block;font-weight:600;margin-bottom:5px}input,select{width:100%;border:1px solid #b8c7be;border-radius:5px;padding:8px 9px;font:inherit;background:#fff}label div{display:flex;align-items:center;gap:7px}label div input{flex:1}em{font-style:normal;color:#67766f;min-width:32px}button{width:100%;border:0;border-radius:5px;background:#216c5c;color:#fff;font-weight:700;padding:11px;font:inherit;cursor:pointer}.error,.fallback{padding:10px;border-radius:5px;margin-top:14px}.error{background:#fff0eb;color:#9a3f24}.fallback{background:#fff6dc;color:#765514}ol{margin:0;padding-left:20px}li{padding:6px 0}
            @media(max-width:840px){main{display:block}aside{height:auto;position:relative;border-right:0}.content{padding:18px}.metrics{grid-template-columns:repeat(2,minmax(0,1fr))}.ranges{grid-template-columns:1fr}}
            """;
}

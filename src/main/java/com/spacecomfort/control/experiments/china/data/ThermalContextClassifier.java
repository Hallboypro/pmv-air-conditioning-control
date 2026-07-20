package com.spacecomfort.control.experiments.china.data;

import java.util.Locale;
import java.util.Map;

/**
 * 根据中国热舒适数据集元数据推断粗粒度热工况。
 * 规则优先识别明确制热，其次制冷、自然通风，最后才使用 AC、季节与室外温度补充判断。
 */
public final class ThermalContextClassifier {
    /** 校准流程保留的工况类型。 */
    public enum Context { COOLING, HEATING, FREE, UNKNOWN }

    /**
     * 推断一条原始记录所属的热工况。
     *
     * @param row 包含建筑运行方式、HVAC、季节和室外温度等字段的原始记录
     * @return 制冷、制热、自然通风或证据不足时的 UNKNOWN
     */
    public Context classify(Map<String, String> row) {
        String operation = normalized(row, "building_operation_mode");
        String hvac = normalized(row, "hvac_mode");
        String season = normalized(row, "season");
        Double outdoor = number(row, "outdoor_temp_reference_c", "real_time_outdoor_temperature_c",
                "mean_daily_outdoor_temperature_c", "running_mean_7_day_outdoor_temperature_c",
                "running_mean_15_day_outdoor_temperature_c", "monthly_mean_outdoor_temperature_c",
                "outdoor_temperature_c");

        if (containsAny(operation, "heating", "radiator", "floor heating", "convection heating", "furnace", "self-heating")) {
            return Context.HEATING;
        }
        if (containsAny(operation, "cooling", "air conditioning", "air conditioner", "split air conditioner", "fan coil")) {
            if (season.contains("summer") || (outdoor != null && outdoor >= 26.0) || operation.contains("cooling")) {
                return Context.COOLING;
            }
        }
        if (containsAny(operation, "naturally ventilated", "natural ventilation") || hvac.equals("fr")) {
            return Context.FREE;
        }
        if (hvac.equals("ac") && season.contains("summer")) {
            return Context.COOLING;
        }
        if (hvac.equals("ac") && season.contains("winter")) {
            return Context.HEATING;
        }
        if (outdoor != null && outdoor >= 26.0) {
            return Context.COOLING;
        }
        if (outdoor != null && outdoor <= 12.0) {
            return Context.HEATING;
        }
        return Context.UNKNOWN;
    }

    private String normalized(Map<String, String> row, String field) {
        return row.getOrDefault(field, "").trim().toLowerCase(Locale.ROOT);
    }

    private Double number(Map<String, String> row, String... fields) {
        for (String field : fields) {
            try {
                String value = row.getOrDefault(field, "").trim();
                if (!value.isEmpty()) {
                    return Double.parseDouble(value);
                }
            } catch (NumberFormatException ignored) {
                // 当前可选字段无法转为数值，继续尝试下一个字段。
            }
        }
        return null;
    }

    private boolean containsAny(String value, String... terms) {
        for (String term : terms) {
            if (value.contains(term)) {
                return true;
            }
        }
        return false;
    }
}

package com.spacecomfort.control.experiments.china.data;

import com.spacecomfort.control.experiments.common.SimpleCsv;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.charset.CodingErrorAction;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 将中国热舒适原始 Class I/II/III CSV 转换为 PMV 实验使用的统一个人级数据。
 *
 * <p>原始文件第一行是分组说明、第二行才是真实表头，且 0.1/0.6/1.1 m 高度字段存在
 * 重复列名。本类固定选择第一个重复测量值（0.1 m），以保持与历史 PMV 评估口径一致。</p>
 */
public final class ChineseRawDatasetPreparer {
    /** 实验统一输出的字段顺序。 */
    public static final List<String> OUTPUT_HEADERS = List.of(
            "source_class", "source_file", "id", "season", "city", "climate_zone",
            "building_type", "building_function", "building_operation_mode", "hvac_mode",
            "outdoor_temperature_c", "mean_daily_outdoor_temperature_c", "monthly_mean_outdoor_temperature_c",
            "ta_0_1_c", "rh_0_1_percent", "air_velocity_0_1_m_s",
            "mean_radiant_temperature_c", "met", "clo", "tsv", "dataset_pmv", "dataset_ppd",
            "thermal_context");

    private ChineseRawDatasetPreparer() {
    }

    /**
     * 从多个原始 Class CSV 读取、筛选并写出统一个人级数据。
     *
     * @param sources 原始 Class I、II、III CSV 路径
     * @param output 筛选后的统一 CSV 输出路径
     * @return 各项保留数量，用于结果报告
     * @throws IOException 数据文件无法读写时抛出
     */
    public static PreparationSummary prepare(List<Path> sources, Path output) throws IOException {
        ThermalContextClassifier classifier = new ThermalContextClassifier();
        List<Map<String, String>> retained = new ArrayList<>();
        long raw = 0;
        long complete = 0;
        long explicitHvac = 0;
        long pmvInRange = 0;
        long unknownContext = 0;
        Map<String, Integer> contextCounts = new LinkedHashMap<>();

        for (Path source : sources) {
            for (Map<String, String> row : readSource(source)) {
                raw++;
                if (!hasRequiredValues(row)) {
                    continue;
                }
                complete++;
                if (!hasExplicitHvacContext(row)) {
                    continue;
                }
                explicitHvac++;
                double pmv = Double.parseDouble(row.get("dataset_pmv"));
                if (pmv < -3.0 || pmv > 3.0) {
                    continue;
                }
                pmvInRange++;
                ThermalContextClassifier.Context context = classifier.classify(row);
                if (context == ThermalContextClassifier.Context.UNKNOWN) {
                    unknownContext++;
                    continue;
                }
                row.put("thermal_context", context.name().toLowerCase(Locale.ROOT));
                contextCounts.merge(row.get("thermal_context"), 1, Integer::sum);
                retained.add(row);
            }
        }
        SimpleCsv.write(output, OUTPUT_HEADERS, retained);
        return new PreparationSummary(raw, complete, explicitHvac, pmvInRange, unknownContext, retained.size(), contextCounts);
    }

    /**
     * 读取单个原始 CSV，并将其重复表头映射成统一字段。
     *
     * @param source 原始 Class CSV 路径
     * @return 每行对应的标准字段记录
     * @throws IOException 文件无法读取时抛出
     */
    private static List<Map<String, String>> readSource(Path source) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(Files.newInputStream(source),
                StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPLACE)
                        .onUnmappableCharacter(CodingErrorAction.REPLACE)))) {
            reader.readLine(); // 原始文件第一行仅为 A/B/C... 分组说明。
            String headerLine = reader.readLine();
            if (headerLine == null) {
                return List.of();
            }
            List<String> header = SimpleCsv.parseLine(stripBom(headerLine));
            HeaderIndex index = HeaderIndex.from(header);
            List<Map<String, String>> rows = new ArrayList<>();
            String line;
            while ((line = reader.readLine()) != null) {
                List<String> values = SimpleCsv.parseLine(line);
                if (clean(index.value(values, "ID")).isEmpty()) {
                    continue;
                }
                Map<String, String> row = new LinkedHashMap<>();
                row.put("source_class", sourceClass(source));
                row.put("source_file", source.getFileName().toString());
                row.put("id", clean(index.value(values, "ID")));
                row.put("season", clean(index.value(values, "A4.Season")));
                row.put("city", clean(index.value(values, "A5.City")));
                row.put("climate_zone", clean(index.value(values, "A6.Climate Zone")));
                row.put("building_type", clean(index.value(values, "B1.Building Type")));
                row.put("building_function", clean(index.value(values, "B2.Building Function")));
                String operation = clean(index.value(values, "B4.Building Operation Mode"));
                row.put("building_operation_mode", operation);
                row.put("hvac_mode", hvacMode(operation));
                row.put("outdoor_temperature_c", clean(index.value(values, "G1.Real-Time Outdoor Temperature")));
                row.put("mean_daily_outdoor_temperature_c", clean(index.value(values, "G2.Mean Daily Outdoor Temperature")));
                row.put("monthly_mean_outdoor_temperature_c", clean(index.value(values, "G3.Monthly Mean Outdoor Temperature")));
                row.put("ta_0_1_c", clean(index.value(values, "E1.Indoor Air Temperature", 1)));
                row.put("rh_0_1_percent", clean(index.value(values, "E2.Indoor Relative Humidity", 1)));
                row.put("air_velocity_0_1_m_s", clean(index.value(values, "E3.Indoor Air Velocity", 1)));
                row.put("mean_radiant_temperature_c", clean(index.value(values, "F2.Mean Radiant Temperature")));
                row.put("met", clean(index.value(values, "D6.Metabolic Rate")));
                row.put("clo", clean(index.value(values, "D5.Clothing Insulation")));
                row.put("tsv", clean(index.value(values, "D1.TSV")));
                row.put("dataset_pmv", clean(index.value(values, "F4.PMV")));
                row.put("dataset_ppd", clean(index.value(values, "F5.PPD")));
                rows.add(row);
            }
            return rows;
        }
    }

    private static boolean hasRequiredValues(Map<String, String> row) {
        for (String field : List.of("ta_0_1_c", "rh_0_1_percent", "air_velocity_0_1_m_s",
                "mean_radiant_temperature_c", "met", "clo", "tsv", "dataset_pmv")) {
            if (SimpleCsv.doubleValue(row, field) == null) {
                return false;
            }
        }
        return true;
    }

    /**
     * 保持与历史 PMV 论文口径一致：仅保留原始建筑运行方式能明确映射为 AC 或 FR 的记录。
     * 不用季节、室外温度等后验推断去补齐缺失 HVAC 标注，避免改变历史评价样本。
     */
    private static boolean hasExplicitHvacContext(Map<String, String> row) {
        String hvac = row.getOrDefault("hvac_mode", "");
        return hvac.equals("AC") || hvac.equals("FR");
    }

    private static String hvacMode(String operationMode) {
        String mode = operationMode.toLowerCase(Locale.ROOT);
        if (mode.contains("naturally")) {
            return "FR";
        }
        return containsAny(mode, "cooling", "heating", "radiator", "conditioner", "fan coil", "furnace",
                "heater", "radiant floor", "radiation", "capillary", "self-heating") ? "AC" : "";
    }

    private static boolean containsAny(String value, String... terms) {
        for (String term : terms) {
            if (value.contains(term)) {
                return true;
            }
        }
        return false;
    }

    private static String sourceClass(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.contains("class i.")) {
            return "Class I";
        }
        if (name.contains("class ii.")) {
            return "Class II";
        }
        return name.contains("class iii.") ? "Class III" : "Unknown";
    }

    private static String clean(String value) {
        String trimmed = value == null ? "" : value.trim();
        return trimmed.equalsIgnoreCase("NA") ? "" : trimmed;
    }

    private static String stripBom(String value) {
        return value.startsWith("\uFEFF") ? value.substring(1) : value;
    }

    /** 通过列名前缀和第几次出现的位置读取原始 CSV 单元格。 */
    private record HeaderIndex(Map<String, List<Integer>> positions) {
        static HeaderIndex from(List<String> header) {
            Map<String, List<Integer>> positions = new LinkedHashMap<>();
            for (int column = 0; column < header.size(); column++) {
                String name = header.get(column);
                for (String key : KEYS) {
                    if (name.startsWith(key)) {
                        positions.computeIfAbsent(key, ignored -> new ArrayList<>()).add(column);
                    }
                }
            }
            return new HeaderIndex(positions);
        }

        String value(List<String> values, String key) {
            return value(values, key, 1);
        }

        String value(List<String> values, String key, int occurrence) {
            List<Integer> columns = positions.get(key);
            if (columns == null || columns.size() < occurrence) {
                return "";
            }
            int column = columns.get(occurrence - 1);
            return column < values.size() ? values.get(column) : "";
        }
    }

    private static final List<String> KEYS = List.of("ID", "A4.Season", "A5.City", "A6.Climate Zone",
            "B1.Building Type", "B2.Building Function", "B4.Building Operation Mode",
            "D1.TSV", "D5.Clothing Insulation", "D6.Metabolic Rate", "E1.Indoor Air Temperature",
            "E2.Indoor Relative Humidity", "E3.Indoor Air Velocity", "F2.Mean Radiant Temperature",
            "F4.PMV", "F5.PPD", "G1.Real-Time Outdoor Temperature", "G2.Mean Daily Outdoor Temperature",
            "G3.Monthly Mean Outdoor Temperature");

    /** 原始、完整、显式 HVAC、范围筛选和工况筛选后的样本数量。 */
    public record PreparationSummary(long rawRows, long completeRows, long explicitHvacRows, long pmvInRangeRows,
                                     long unknownContextRows, long retainedRows,
                                     Map<String, Integer> contextCounts) {
    }
}

package com.spacecomfort.control.experiments.china.data;

import com.spacecomfort.control.experiments.common.SimpleCsv;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 生成中国热舒适数据集的个人级 PMV 校准数据。
 * 保留 PMV 输入和 TSV 完整、且原始 PMV 位于 [-3, 3] 的记录，并追加热工况字段。
 */
public final class ChineseDatasetFilter {
    private static final List<String> REQUIRED_FIELDS = List.of(
            "ta_0_1_c", "rh_0_1_percent", "air_velocity_0_1_m_s", "mean_radiant_temperature_c", "met", "clo", "tsv", "dataset_pmv");

    private ChineseDatasetFilter() {
    }

    /**
     * 执行源数据筛选。
     *
     * @param args 依次为原始 CSV 路径和筛选后 CSV 路径
     * @throws Exception 输入无法读取或输出无法写入时抛出
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            System.err.println("用法: ChineseDatasetFilter <source.csv> <filtered.csv>");
            return;
        }
        List<Map<String, String>> source = SimpleCsv.read(Path.of(args[0]));
        ThermalContextClassifier classifier = new ThermalContextClassifier();
        List<Map<String, String>> retained = new ArrayList<>();
        int complete = 0;
        for (Map<String, String> row : source) {
            if (!hasAllRequiredValues(row)) {
                continue;
            }
            complete++;
            double datasetPmv = Double.parseDouble(row.get("dataset_pmv"));
            if (datasetPmv < -3.0 || datasetPmv > 3.0) {
                continue;
            }
            ThermalContextClassifier.Context context = classifier.classify(row);
            if (context == ThermalContextClassifier.Context.UNKNOWN) {
                continue;
            }
            row.put("thermal_context", context.name().toLowerCase());
            retained.add(row);
        }
        List<String> headers = new ArrayList<>(source.isEmpty() ? List.of() : new ArrayList<>(source.get(0).keySet()));
        headers.add("thermal_context");
        SimpleCsv.write(Path.of(args[1]), headers, retained);
        System.out.printf("原始样本: %d，PMV 输入完整样本: %d，最终保留样本: %d%n", source.size(), complete, retained.size());
    }

    private static boolean hasAllRequiredValues(Map<String, String> row) {
        for (String field : REQUIRED_FIELDS) {
            if (SimpleCsv.doubleValue(row, field) == null) {
                return false;
            }
        }
        return true;
    }
}

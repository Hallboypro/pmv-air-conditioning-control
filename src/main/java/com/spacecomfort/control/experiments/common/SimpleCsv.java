package com.spacecomfort.control.experiments.common;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 用于本地可复现实验的轻量 UTF-8 CSV 读写工具。
 * 支持带引号的逗号和转义引号，并刻意不引入第三方依赖。
 */
public final class SimpleCsv {
    private SimpleCsv() {
    }

    /**
     * 将 CSV 读取为以表头为键的行记录。
     *
     * @param path 输入 UTF-8 CSV 路径
     * @return 保留表头顺序的行记录
     * @throws IOException 源文件无法读取时抛出
     */
    public static List<Map<String, String>> read(Path path) throws IOException {
        try (BufferedReader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            String headerLine = reader.readLine();
            if (headerLine == null) {
                return List.of();
            }
            List<String> headers = parseLine(stripBom(headerLine));
            List<Map<String, String>> rows = new ArrayList<>();
            String line;
            while ((line = reader.readLine()) != null) {
                List<String> values = parseLine(line);
                Map<String, String> row = new LinkedHashMap<>();
                for (int index = 0; index < headers.size(); index++) {
                    row.put(headers.get(index), index < values.size() ? values.get(index) : "");
                }
                rows.add(row);
            }
            return rows;
        }
    }

    /**
     * 将以表头为键的行记录写入 UTF-8 CSV 文件。
     *
     * @param path 输出路径
     * @param headers 按顺序写入的表头
     * @param rows 待写入记录
     * @throws IOException 输出无法写入时抛出
     */
    public static void write(Path path, List<String> headers, List<Map<String, String>> rows) throws IOException {
        Files.createDirectories(path.getParent());
        try (BufferedWriter writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
            writer.write(String.join(",", headers));
            writer.newLine();
            for (Map<String, String> row : rows) {
                List<String> values = new ArrayList<>();
                for (String header : headers) {
                    values.add(escape(row.getOrDefault(header, "")));
                }
                writer.write(String.join(",", values));
                writer.newLine();
            }
        }
    }

    /** @return 有限数值；字段为空或非数值时返回 null。 */
    public static Double doubleValue(Map<String, String> row, String field) {
        String value = row.getOrDefault(field, "").trim();
        if (value.isEmpty()) {
            return null;
        }
        try {
            double number = Double.parseDouble(value);
            return Double.isFinite(number) ? number : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /**
     * 解析一行 CSV 文本。
     *
     * <p>该方法供具有重复列名的原始数据读取器复用；调用方可保留列的位置，
     * 避免将重复表头压缩为 Map 后丢失测量高度信息。</p>
     *
     * @param line 一行 CSV 文本
     * @return 按原始列顺序解析出的单元格
     */
    public static List<String> parseLine(String line) {
        List<String> values = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (int index = 0; index < line.length(); index++) {
            char character = line.charAt(index);
            if (character == '"') {
                if (quoted && index + 1 < line.length() && line.charAt(index + 1) == '"') {
                    current.append('"');
                    index++;
                } else {
                    quoted = !quoted;
                }
            } else if (character == ',' && !quoted) {
                values.add(current.toString());
                current.setLength(0);
            } else {
                current.append(character);
            }
        }
        values.add(current.toString());
        return values;
    }

    private static String escape(String value) {
        if (value.indexOf(',') >= 0 || value.indexOf('"') >= 0 || value.indexOf('\n') >= 0) {
            return '"' + value.replace("\"", "\"\"") + '"';
        }
        return value;
    }

    private static String stripBom(String value) {
        return value.startsWith("\uFEFF") ? value.substring(1) : value;
    }
}

package com.smartchat.smartchat.files.conversion;

import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** CSV to JSON and back. Values stay text: no guessing whether "007" is a number. */
public final class DataConverters {

    private DataConverters() {
    }

    static String text(byte[] bytes) {
        String text = new String(bytes, StandardCharsets.UTF_8);
        return text.startsWith("﻿") ? text.substring(1) : text; // Excel's byte order mark
    }

    /** Each row becomes an object keyed by the header row. */
    @Component
    public static class CsvToJson implements Converter {

        private final JsonMapper jsonMapper;

        public CsvToJson(JsonMapper jsonMapper) {
            this.jsonMapper = jsonMapper;
        }

        @Override
        public boolean accepts(String contentType) {
            return "text/csv".equals(contentType);
        }

        @Override
        public ConversionFormat target() {
            return ConversionFormat.JSON;
        }

        @Override
        public String label() {
            return "JSON (one object per row)";
        }

        @Override
        public ConvertedFile convert(byte[] source, ConversionOptions options, ConversionLimits limits) {
            String text = text(source);
            List<List<String>> rows = Csv.parse(text, Csv.detectDelimiter(text));
            if (rows.isEmpty()) {
                throw new ConversionException("This CSV file is empty.");
            }
            List<String> header = columnNames(rows.get(0));

            ArrayNode result = jsonMapper.createArrayNode();
            for (List<String> row : rows.subList(1, rows.size())) {
                if (row.stream().allMatch(String::isBlank)) {
                    continue;
                }
                ObjectNode object = result.addObject();
                for (int i = 0; i < Math.max(header.size(), row.size()); i++) {
                    String name = i < header.size() ? header.get(i) : "column_" + (i + 1);
                    object.put(name, i < row.size() ? row.get(i) : "");
                }
            }
            byte[] json = jsonMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(result);
            return ConvertedFile.of(json, "application/json", "json");
        }

        /** Blank headers become column_N; repeated ones get _2, _3... so no value is overwritten. */
        static List<String> columnNames(List<String> header) {
            List<String> names = new ArrayList<>();
            Set<String> used = new HashSet<>();
            for (int i = 0; i < header.size(); i++) {
                String base = header.get(i).strip();
                if (base.isEmpty()) {
                    base = "column_" + (i + 1);
                }
                String name = base;
                for (int n = 2; !used.add(name); n++) {
                    name = base + "_" + n;
                }
                names.add(name);
            }
            return names;
        }
    }

    /**
     * An array of objects becomes rows; the columns are every key seen, in first-seen order.
     * Nested objects and arrays are written as JSON text in their cell.
     */
    @Component
    public static class JsonToCsv implements Converter {

        private final JsonMapper jsonMapper;

        public JsonToCsv(JsonMapper jsonMapper) {
            this.jsonMapper = jsonMapper;
        }

        @Override
        public boolean accepts(String contentType) {
            return "application/json".equals(contentType);
        }

        @Override
        public ConversionFormat target() {
            return ConversionFormat.CSV;
        }

        @Override
        public String label() {
            return "CSV (opens in Excel)";
        }

        @Override
        public ConvertedFile convert(byte[] source, ConversionOptions options, ConversionLimits limits) {
            JsonNode root;
            try {
                root = jsonMapper.readTree(text(source));
            } catch (JacksonException e) {
                throw new ConversionException("This isn't valid JSON, so it can't be turned into a table.", e);
            }
            List<JsonNode> records = records(root);
            if (records.isEmpty()) {
                throw new ConversionException("There's nothing to put in a table: the JSON has no records.");
            }

            Set<String> columns = new LinkedHashSet<>();
            for (JsonNode record : records) {
                if (record.isObject()) {
                    columns.addAll(record.propertyNames());
                } else {
                    columns.add("value");
                }
            }

            List<List<String>> rows = new ArrayList<>();
            rows.add(columns.stream().map(Csv::neutralizeFormula).toList());
            for (JsonNode record : records) {
                List<String> row = new ArrayList<>();
                for (String column : columns) {
                    JsonNode value = record.isObject() ? record.get(column) : ("value".equals(column) ? record : null);
                    row.add(Csv.neutralizeFormula(cell(value)));
                }
                rows.add(row);
            }
            return ConvertedFile.of(Csv.write(rows).getBytes(StandardCharsets.UTF_8), "text/csv", "csv");
        }

        /**
         * The rows: a top-level array, or the array inside an object such as {"users": [...]},
         * or a single object as one row.
         */
        private static List<JsonNode> records(JsonNode root) {
            if (root.isArray()) {
                return new ArrayList<>(root.values());
            }
            if (root.isObject()) {
                List<JsonNode> arrays = root.properties().stream().map(Map.Entry::getValue).filter(JsonNode::isArray).toList();
                if (arrays.size() == 1) {
                    return new ArrayList<>(arrays.get(0).values());
                }
                return List.of(root);
            }
            return List.of();
        }

        private static String cell(JsonNode value) {
            if (value == null || value.isNull() || value.isMissingNode()) {
                return "";
            }
            if (value.isContainer()) {
                return value.toString();
            }
            return value.asString();
        }
    }
}

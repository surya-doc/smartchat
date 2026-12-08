package com.smartchat.smartchat.files.conversion;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DataConvertersTest {

    private final JsonMapper json = JsonMapper.builder().build();
    private final Converter csvToJson = new DataConverters.CsvToJson(json);
    private final Converter jsonToCsv = new DataConverters.JsonToCsv(json);

    private String convert(Converter converter, String input) {
        ConvertedFile result;
        try {
            result = converter.convert(input.getBytes(StandardCharsets.UTF_8), ConversionOptions.DEFAULT, ConversionLimits.DEFAULT);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return new String(result.bytes(), StandardCharsets.UTF_8);
    }

    @Test
    void csvRowsBecomeObjectsKeyedByTheHeader() {
        JsonNode rows = json.readTree(convert(csvToJson, "name,city\nAsha,Pune\nRavi,Delhi\n"));

        assertThat(rows.size()).isEqualTo(2);
        assertThat(rows.get(0).get("name").asString()).isEqualTo("Asha");
        assertThat(rows.get(1).get("city").asString()).isEqualTo("Delhi");
    }

    @Test
    void handlesQuotesCommasAndLineBreaksInsideFields() {
        String csv = "id,note\r\n1,\"Hello, \"\"world\"\"\nsecond line\"\r\n";

        JsonNode rows = json.readTree(convert(csvToJson, csv));

        assertThat(rows.get(0).get("note").asString()).isEqualTo("Hello, \"world\"\nsecond line");
    }

    @Test
    void understandsSemicolonCsvAndExcelsByteOrderMark() {
        JsonNode rows = json.readTree(convert(csvToJson, "﻿name;amount\nTea;12,50\n"));

        assertThat(rows.get(0).get("name").asString()).isEqualTo("Tea");
        assertThat(rows.get(0).get("amount").asString()).isEqualTo("12,50");
    }

    @Test
    void blankAndRepeatedHeadersDontOverwriteValues() {
        JsonNode rows = json.readTree(convert(csvToJson, "a,a,\n1,2,3\n"));

        assertThat(rows.get(0).get("a").asString()).isEqualTo("1");
        assertThat(rows.get(0).get("a_2").asString()).isEqualTo("2");
        assertThat(rows.get(0).get("column_3").asString()).isEqualTo("3");
    }

    @Test
    void anEmptyCsvIsExplained() {
        assertThatThrownBy(() -> convert(csvToJson, ""))
                .isInstanceOf(ConversionException.class)
                .hasMessageContaining("empty");
    }

    @Test
    void objectsBecomeRowsWithEveryKeyAsAColumn() {
        String csv = convert(jsonToCsv, """
                [{"name": "Asha", "age": 31}, {"name": "Ravi", "city": "Delhi", "tags": ["a", "b"]}]
                """);

        assertThat(csv).isEqualTo("""
                name,age,city,tags\r
                Asha,31,,\r
                Ravi,,Delhi,"[""a"",""b""]"\r
                """);
    }

    @Test
    void findsTheArrayInsideAWrapperObject() {
        String csv = convert(jsonToCsv, "{\"users\": [{\"id\": 1}, {\"id\": 2}]}");

        assertThat(csv).isEqualTo("id\r\n1\r\n2\r\n");
    }

    @Test
    void formulasAreNeutralizedButNegativeNumbersAreNot() {
        String csv = convert(jsonToCsv, "[{\"a\": \"=HYPERLINK(\\\"http://evil\\\")\", \"b\": \"-42\", \"c\": -7}]");

        assertThat(csv).contains("'=HYPERLINK").contains(",-42,").contains(",-7");
    }

    @Test
    void invalidJsonIsExplained() {
        assertThatThrownBy(() -> convert(jsonToCsv, "{not json"))
                .isInstanceOf(ConversionException.class)
                .hasMessageContaining("isn't valid JSON");
    }

    @Test
    void csvRoundTrips() {
        String original = "name,quote\r\nAsha,\"She said \"\"hi\"\", then left\"\r\n";

        String back = convert(jsonToCsv, convert(csvToJson, original));

        assertThat(back).isEqualTo(original);
    }
}

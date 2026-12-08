package com.smartchat.smartchat.files.conversion;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ConverterRegistryTest {

    private final JsonMapper json = JsonMapper.builder().build();
    private final ConverterRegistry registry = new ConverterRegistry(List.of(
            new ImageConverters.ToPng(), new ImageConverters.ToJpeg(), new ImageToPdfConverter(),
            new PdfConverters.ToPngPages(), new PdfConverters.ToText(),
            new DataConverters.CsvToJson(json), new DataConverters.JsonToCsv(json)));

    private List<ConversionFormat> targets(String contentType) {
        return registry.targetsFor(contentType).stream().map(Converter::target).toList();
    }

    @Test
    void offersWhatEachKindOfFileCanBecome() {
        assertThat(targets("image/webp")).containsExactly(ConversionFormat.PNG, ConversionFormat.JPG, ConversionFormat.PDF);
        assertThat(targets("application/pdf")).containsExactly(ConversionFormat.PNG, ConversionFormat.TXT);
        assertThat(targets("text/csv")).containsExactly(ConversionFormat.JSON);
        assertThat(targets("application/json")).containsExactly(ConversionFormat.CSV);
    }

    @Test
    void offersNothingForFilesItCantConvert() {
        assertThat(targets("application/zip")).isEmpty();
        assertThat(targets("application/vnd.openxmlformats-officedocument.wordprocessingml.document")).isEmpty();
    }

    @Test
    void findsTheConverterForATypeAndFormat() {
        assertThat(registry.find("application/pdf", ConversionFormat.PNG)).get().isInstanceOf(PdfConverters.ToPngPages.class);
        assertThat(registry.find("image/png", ConversionFormat.PNG)).get().isInstanceOf(ImageConverters.ToPng.class);
        assertThat(registry.find("text/csv", ConversionFormat.PDF)).isEmpty();
    }

    @Test
    void namesTheOutputAfterTheOriginal() {
        assertThat(ConversionService.outputName("holiday.webp", "jpg")).isEqualTo("holiday.jpg");
        assertThat(ConversionService.outputName("report.final.pdf", "zip")).isEqualTo("report.final-pages.zip");
        assertThat(ConversionService.outputName("README", "txt")).isEqualTo("README.txt");
    }

    @Test
    void parsesFormatIdsLeniently() {
        assertThat(ConversionFormat.fromId(" JPG ")).contains(ConversionFormat.JPG);
        assertThat(ConversionFormat.fromId("docx")).isEmpty();
        assertThat(ConversionFormat.fromId(null)).isEmpty();
    }
}

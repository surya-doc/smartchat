package com.smartchat.smartchat.api;

import com.jayway.jsonpath.JsonPath;
import com.smartchat.smartchat.IntegrationTestBase;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Upload, convert in place, then send the converted file. */
class ConversionApiTests extends IntegrationTestBase {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    @Test
    void anImageCanBeConvertedAndTheResultSent() throws Exception {
        TestUser alice = registerUser();
        TestUser bob = registerUser();
        long fileId = upload(alice, "holiday photo.png", ProfileApiTests.png(400, 300));

        mockMvc.perform(get("/api/files/{id}/conversions", fileId).header(HttpHeaders.AUTHORIZATION, alice.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].format").value(org.hamcrest.Matchers.contains("png", "jpg", "pdf")))
                .andExpect(jsonPath("$[1].quality").value(true));

        String started = mockMvc.perform(post("/api/files/{id}/conversions", fileId)
                        .header(HttpHeaders.AUTHORIZATION, alice.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target\": \"jpg\", \"maxDimension\": 200, \"quality\": \"medium\"}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.sourceFileId").value((int) fileId))
                .andReturn().getResponse().getContentAsString();
        long jobId = ((Number) JsonPath.read(started, "$.id")).longValue();

        String done = awaitFinished(alice, jobId);
        assertThat(JsonPath.<String>read(done, "$.status")).isEqualTo("DONE");
        assertThat(JsonPath.<String>read(done, "$.result.name")).isEqualTo("holiday photo.jpg");
        assertThat(JsonPath.<String>read(done, "$.result.contentType")).isEqualTo("image/jpeg");
        assertThat(JsonPath.<Integer>read(done, "$.result.width")).isEqualTo(200);
        assertThat(JsonPath.<Integer>read(done, "$.result.height")).isEqualTo(150);
        long resultId = ((Number) JsonPath.read(done, "$.result.id")).longValue();

        mockMvc.perform(post("/api/dm")
                        .header(HttpHeaders.AUTHORIZATION, alice.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverId\": %d, \"attachmentId\": %d}".formatted(userId(bob), resultId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.attachment.name").value("holiday photo.jpg"));
    }

    @Test
    void textCanBeExtractedFromAPdf() throws Exception {
        TestUser alice = registerUser();
        long fileId = upload(alice, "minutes.pdf", pdfWithText("Action items for Monday"));

        long jobId = start(alice, fileId, "txt");
        String done = awaitFinished(alice, jobId);

        assertThat(JsonPath.<String>read(done, "$.status")).isEqualTo("DONE");
        mockMvc.perform(get(JsonPath.<String>read(done, "$.result.url")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Action items for Monday")));
    }

    @Test
    void aConversionThatCantBeDoneSaysWhy() throws Exception {
        TestUser alice = registerUser();
        long fileId = upload(alice, "broken.json", "{not json".getBytes(StandardCharsets.UTF_8));

        String done = awaitFinished(alice, start(alice, fileId, "csv"));

        assertThat(JsonPath.<String>read(done, "$.status")).isEqualTo("FAILED");
        assertThat(JsonPath.<String>read(done, "$.error")).contains("isn't valid JSON");
    }

    @Test
    void formatsAFileCantBecomeAreRejected() throws Exception {
        TestUser alice = registerUser();
        long fileId = upload(alice, "list.csv", "a,b\n1,2\n".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(post("/api/files/{id}/conversions", fileId)
                        .header(HttpHeaders.AUTHORIZATION, alice.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target\": \"pdf\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("This file can't be converted to PDF."));
    }

    @Test
    void nobodyElseCanConvertYourUploadOrSeeTheJob() throws Exception {
        TestUser alice = registerUser();
        TestUser mallory = registerUser();
        long fileId = upload(alice, "private.png", ProfileApiTests.png(50, 50));
        long jobId = start(alice, fileId, "jpg");

        mockMvc.perform(get("/api/files/{id}/conversions", fileId).header(HttpHeaders.AUTHORIZATION, mallory.bearer()))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/files/{id}/conversions", fileId)
                        .header(HttpHeaders.AUTHORIZATION, mallory.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target\": \"jpg\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/conversions/{id}", jobId).header(HttpHeaders.AUTHORIZATION, mallory.bearer()))
                .andExpect(status().isNotFound());
    }

    @Test
    void aFileAlreadySentCantBeConverted() throws Exception {
        TestUser alice = registerUser();
        TestUser bob = registerUser();
        long fileId = upload(alice, "sent.png", ProfileApiTests.png(50, 50));
        mockMvc.perform(post("/api/dm")
                        .header(HttpHeaders.AUTHORIZATION, alice.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverId\": %d, \"attachmentId\": %d}".formatted(userId(bob), fileId)))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/files/{id}/conversions", fileId).header(HttpHeaders.AUTHORIZATION, alice.bearer()))
                .andExpect(status().isConflict());
    }

    // ---------- helpers ----------

    private long upload(TestUser user, String name, byte[] bytes) throws Exception {
        String json = mockMvc.perform(multipart("/api/files")
                        .file(new MockMultipartFile("file", name, "application/octet-stream", bytes))
                        .header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    private long start(TestUser user, long fileId, String target) throws Exception {
        String json = mockMvc.perform(post("/api/files/{id}/conversions", fileId)
                        .header(HttpHeaders.AUTHORIZATION, user.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"target\": \"%s\"}".formatted(target)))
                .andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(json, "$.id")).longValue();
    }

    /** Conversions run in the background: poll until the job is DONE or FAILED. */
    private String awaitFinished(TestUser user, long jobId) {
        String[] last = new String[1];
        await().atMost(TIMEOUT).pollInterval(Duration.ofMillis(200)).until(() -> {
            last[0] = mockMvc.perform(get("/api/conversions/{id}", jobId).header(HttpHeaders.AUTHORIZATION, user.bearer()))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            String state = JsonPath.read(last[0], "$.status");
            return state.equals("DONE") || state.equals("FAILED");
        });
        return last[0];
    }

    private static byte[] pdfWithText(String text) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                stream.beginText();
                stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                stream.newLineAtOffset(72, 700);
                stream.showText(text);
                stream.endText();
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }
}

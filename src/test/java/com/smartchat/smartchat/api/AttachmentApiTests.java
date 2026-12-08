package com.smartchat.smartchat.api;

import com.jayway.jsonpath.JsonPath;
import com.smartchat.smartchat.IntegrationTestBase;
import com.smartchat.smartchat.files.FileService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AttachmentApiTests extends IntegrationTestBase {

    private static final byte[] PDF = "%PDF-1.7\n1 0 obj\n<< >>\nendobj\n%%EOF".getBytes(StandardCharsets.US_ASCII);

    @Autowired
    private FileService fileService;

    @Test
    void aFileCanBeSentInARoomAndDownloadedByItsMembers() throws Exception {
        TestUser owner = registerUser();
        long roomId = createRoom(owner, "files-" + owner.username(), false);

        String upload = upload(owner, "Résumé 2026.pdf", PDF);
        long fileId = ((Number) JsonPath.read(upload, "$.id")).longValue();

        String message = mockMvc.perform(post("/api/rooms/{id}/messages", roomId)
                        .header(HttpHeaders.AUTHORIZATION, owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attachmentId\": %d}".formatted(fileId)))   // no caption needed
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content").value(""))
                .andExpect(jsonPath("$.attachment.name").value("Résumé 2026.pdf"))
                .andExpect(jsonPath("$.attachment.contentType").value("application/pdf"))
                .andExpect(jsonPath("$.attachment.size").value(PDF.length))
                .andExpect(jsonPath("$.attachment.image").value(false))
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(get("/api/rooms/{id}/messages", roomId).header(HttpHeaders.AUTHORIZATION, owner.bearer()))
                .andExpect(jsonPath("$[0].attachment.id").value((int) fileId));

        // Documents download instead of opening in the browser, under their original name.
        String url = JsonPath.read(message, "$.attachment.url");
        mockMvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/pdf"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, startsWith("attachment")))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("filename*=UTF-8''R%C3%A9sum%C3%A9")))
                .andExpect(content().bytes(PDF));
    }

    @Test
    void imagesComeWithTheirSize() throws Exception {
        TestUser owner = registerUser();

        mockMvc.perform(multipart("/api/files")
                        .file(new MockMultipartFile("file", "screenshot.png", "image/png", ProfileApiTests.png(320, 200)))
                        .header(HttpHeaders.AUTHORIZATION, owner.bearer()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.image").value(true))
                .andExpect(jsonPath("$.width").value(320))
                .andExpect(jsonPath("$.height").value(200));
    }

    @Test
    void aMessageNeedsTextOrAFile() throws Exception {
        TestUser owner = registerUser();
        long roomId = createRoom(owner, "empty-" + owner.username(), false);

        mockMvc.perform(post("/api/rooms/{id}/messages", roomId)
                        .header(HttpHeaders.AUTHORIZATION, owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\": \"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Write a message or attach a file."));
    }

    @Test
    void onlyTheUploaderCanSendAFileAndOnlyOnce() throws Exception {
        TestUser owner = registerUser();
        TestUser other = registerUser();
        long roomId = createRoom(owner, "once-" + owner.username(), false);
        long otherRoom = createRoom(other, "theirs-" + other.username(), false);
        long fileId = ((Number) JsonPath.read(upload(owner, "plan.pdf", PDF), "$.id")).longValue();

        // Someone else can't send my upload (and can't tell it exists).
        mockMvc.perform(post("/api/rooms/{id}/messages", otherRoom)
                        .header(HttpHeaders.AUTHORIZATION, other.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attachmentId\": %d}".formatted(fileId)))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/rooms/{id}/messages", roomId)
                        .header(HttpHeaders.AUTHORIZATION, owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\": \"the plan\", \"attachmentId\": %d}".formatted(fileId)))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/rooms/{id}/messages", roomId)
                        .header(HttpHeaders.AUTHORIZATION, owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\": \"again\", \"attachmentId\": %d}".formatted(fileId)))
                .andExpect(status().isConflict());
    }

    @Test
    void unsupportedAndOversizedFilesAreRejected() throws Exception {
        TestUser owner = registerUser();

        mockMvc.perform(multipart("/api/files")
                        .file(new MockMultipartFile("file", "page.html", "text/html", "<html><script>x</script></html>".getBytes()))
                        .header(HttpHeaders.AUTHORIZATION, owner.bearer()))
                .andExpect(status().isUnsupportedMediaType());

        byte[] big = new byte[1024 * 1024 + 1]; // over the free limit in application-test.yml
        System.arraycopy(PDF, 0, big, 0, PDF.length);
        mockMvc.perform(multipart("/api/files")
                        .file(new MockMultipartFile("file", "big.pdf", "application/pdf", big))
                        .header(HttpHeaders.AUTHORIZATION, owner.bearer()))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.detail").value(containsString("Premium")));
    }

    @Test
    void filesCanBeSentInDirectMessages() throws Exception {
        TestUser alice = registerUser();
        TestUser bob = registerUser();
        long aliceId = userId(alice);
        long bobId = userId(bob);
        long fileId = ((Number) JsonPath.read(upload(alice, "notes.txt", "remember the milk".getBytes()), "$.id")).longValue();

        mockMvc.perform(post("/api/dm")
                        .header(HttpHeaders.AUTHORIZATION, alice.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"receiverId\": %d, \"attachmentId\": %d}".formatted(bobId, fileId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.attachment.name").value("notes.txt"))
                .andExpect(jsonPath("$.attachment.contentType").value("text/plain"));

        // The conversation list shows the file name when there is no text.
        mockMvc.perform(get("/api/dm").header(HttpHeaders.AUTHORIZATION, bob.bearer()))
                .andExpect(jsonPath("$[?(@.userId == %d)].lastMessage".formatted(aliceId)).value("📎 notes.txt"));
    }

    @Test
    void deletingAMessageDeletesItsFile() throws Exception {
        TestUser owner = registerUser();
        long roomId = createRoom(owner, "delete-" + owner.username(), false);
        long fileId = ((Number) JsonPath.read(upload(owner, "old.pdf", PDF), "$.id")).longValue();
        String sent = mockMvc.perform(post("/api/rooms/{id}/messages", roomId)
                        .header(HttpHeaders.AUTHORIZATION, owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attachmentId\": %d}".formatted(fileId)))
                .andReturn().getResponse().getContentAsString();
        String url = JsonPath.read(sent, "$.attachment.url");
        long messageId = ((Number) JsonPath.read(sent, "$.id")).longValue();

        mockMvc.perform(delete("/api/messages/{id}", messageId).header(HttpHeaders.AUTHORIZATION, owner.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attachment").value(nullValue()));

        fileService.deleteUnreferencedFiles(); // orphan-ttl is 0 in tests
        mockMvc.perform(get(url)).andExpect(status().isNotFound());
    }

    @Test
    void uploadsThatAreNeverSentAreCleanedUp() throws Exception {
        TestUser owner = registerUser();
        String upload = upload(owner, "draft.pdf", PDF);

        fileService.deleteUnreferencedFiles();

        mockMvc.perform(get(JsonPath.<String>read(upload, "$.url"))).andExpect(status().isNotFound());
    }

    private String upload(TestUser user, String name, byte[] bytes) throws Exception {
        return mockMvc.perform(multipart("/api/files")
                        .file(new MockMultipartFile("file", name, "application/octet-stream", bytes))
                        .header(HttpHeaders.AUTHORIZATION, user.bearer()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }
}

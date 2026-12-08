package com.financehealth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Ảnh trong ghi chú: tải lên, hiển thị trong bảng, sao chép, xóa ảnh, dọn file khi xóa vĩnh viễn. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NoteImageFlowIntegrationTest {

    private static final Path UPLOADS = Path.of("./target/test-uploads").toAbsolutePath().normalize();
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 0};

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    private String bearer;

    private JsonNode call(MockHttpServletRequestBuilder req, String body, int expected) throws Exception {
        req.header("Authorization", bearer);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        var res = mvc.perform(req).andExpect(status().is(expected)).andReturn().getResponse();
        res.setCharacterEncoding("UTF-8");
        String text = res.getContentAsString();
        return text.isEmpty() ? null : json.readTree(text);
    }

    private JsonNode upload(long noteId, String type, byte[] data, int expected) throws Exception {
        var req = multipart("/api/notes/" + noteId + "/images")
                .file(new MockMultipartFile("file", "clip", type, data))
                .param("width", "800").param("height", "600");
        return call(req, null, expected);
    }

    private static Path fileOf(long imageId, JdbcTemplate jdbc) {
        String key = jdbc.queryForObject("SELECT storage_key FROM note_images WHERE id = ?", String.class, imageId);
        return UPLOADS.resolve(key);
    }

    private static JsonNode note(JsonNode board, long id) {
        for (JsonNode n : board.get("notes")) if (n.get("id").asLong() == id) return n;
        return null;
    }

    @Test
    void imageFlow() throws Exception {
        JsonNode auth = json.readTree(mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"i" + UUID.randomUUID() + "@test.vn\",\"password\":\"matkhau123\",\"displayName\":\"Thịnh\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        bearer = "Bearer " + auth.get("token").asText();

        // Ghi chú chỉ có ảnh: tạo trống được khi báo withImages
        call(post("/api/notes"), "{\"title\":\"\"}", 400);
        JsonNode created = call(post("/api/notes"), "{\"title\":\"\",\"withImages\":true}", 200);
        long id = created.get("id").asLong();
        assertThat(created.get("images").size()).isZero();

        JsonNode withImg = upload(id, "image/png", PNG, 200);
        assertThat(withImg.get("images").size()).isEqualTo(1);
        JsonNode img = withImg.at("/images/0");
        long imageId = img.get("id").asLong();
        assertThat(img.get("url").asText()).contains("/files/notes/").contains("sig=");
        assertThat(img.get("width").asInt()).isEqualTo(800);
        assertThat(Files.exists(fileOf(imageId, jdbc))).isTrue();

        // Sai định dạng, file trống
        upload(id, "application/pdf", PNG, 400);
        upload(id, "image/png", new byte[0], 400);

        // Ảnh thứ hai giữ thứ tự; bảng ghi chú trả ảnh kèm theo
        long second = upload(id, "image/webp", PNG, 200).at("/images/1/id").asLong();
        JsonNode board = call(get("/api/notes"), null, 200);
        assertThat(note(board, id).get("images").size()).isEqualTo(2);
        assertThat(note(board, id).at("/images/0/id").asLong()).isEqualTo(imageId);

        // Bản sao có file riêng
        JsonNode copy = call(post("/api/notes/" + id + "/copy"), null, 200);
        long copyId = copy.get("id").asLong();
        assertThat(copy.get("images").size()).isEqualTo(2);
        Path copyFile = fileOf(copy.at("/images/0/id").asLong(), jdbc);
        assertThat(copyFile).isNotEqualTo(fileOf(imageId, jdbc));
        assertThat(Files.exists(copyFile)).isTrue();

        // Xóa một ảnh: mất dòng và file
        Path secondFile = fileOf(second, jdbc);
        JsonNode afterDel = call(delete("/api/notes/" + id + "/images/" + second), null, 200);
        assertThat(afterDel.get("images").size()).isEqualTo(1);
        assertThat(Files.exists(secondFile)).isFalse();
        call(delete("/api/notes/" + copyId + "/images/" + imageId), null, 404);

        // Người khác không thêm/xóa ảnh được
        String mine = bearer;
        JsonNode other = json.readTree(mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"o" + UUID.randomUUID() + "@test.vn\",\"password\":\"matkhau123\",\"displayName\":\"Khác\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        bearer = "Bearer " + other.get("token").asText();
        upload(id, "image/png", PNG, 404);
        call(delete("/api/notes/" + id + "/images/" + imageId), null, 404);
        bearer = mine;

        // Trong thùng rác: không thêm ảnh; xóa vĩnh viễn thì dọn file
        Path firstFile = fileOf(imageId, jdbc);
        call(patch("/api/notes/" + id), "{\"trashed\":true}", 200);
        upload(id, "image/png", PNG, 400);
        call(delete("/api/notes/" + id), null, 204);
        assertThat(Files.exists(firstFile)).isFalse();
        assertThat(Files.exists(copyFile)).isTrue();

        // Dọn sạch thùng rác cũng xóa file
        call(patch("/api/notes/" + copyId), "{\"trashed\":true}", 200);
        call(delete("/api/notes/trash"), null, 200);
        assertThat(Files.exists(copyFile)).isFalse();

        // Quá 7 ngày trong thùng rác: tự xóa kèm file khi tải bảng
        long old = call(post("/api/notes"), "{\"title\":\"cũ\"}", 200).get("id").asLong();
        long oldImg = upload(old, "image/jpeg", PNG, 200).at("/images/0/id").asLong();
        Path oldFile = fileOf(oldImg, jdbc);
        jdbc.update("UPDATE notes SET trashed_at = now() - interval '8 days' WHERE id = ?", old);
        call(get("/api/notes"), null, 200);
        assertThat(Files.exists(oldFile)).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM note_images WHERE note_id = ?", Long.class, old)).isZero();
    }
}

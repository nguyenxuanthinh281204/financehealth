package com.financehealth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Món ăn ngoài thực đơn: thêm, tự tính kcal từ macro, sửa, xóa, gợi ý gần đây, tách người dùng. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ExtraFoodFlowIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private JsonNode call(String bearer, MockHttpServletRequestBuilder req, String body, int expected) throws Exception {
        req.header("Authorization", bearer);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(body);
        var res = mvc.perform(req).andExpect(status().is(expected)).andReturn().getResponse();
        res.setCharacterEncoding("UTF-8");
        String text = res.getContentAsString();
        return text.isEmpty() ? null : json.readTree(text);
    }

    private String register() throws Exception {
        JsonNode auth = json.readTree(mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"x" + UUID.randomUUID() + "@test.vn\",\"password\":\"matkhau123\",\"displayName\":\"Thịnh\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        return "Bearer " + auth.get("token").asText();
    }

    @Test
    void extraFoodFlow() throws Exception {
        String a = register();
        String day = LocalDate.now().toString();
        String other = LocalDate.now().minusDays(1).toString();

        JsonNode d = call(a, get("/api/extra-foods?date=" + day), null, 200);
        assertThat(d.get("items").size()).isZero();

        // Chỉ có tên, không có dinh dưỡng
        d = call(a, post("/api/extra-foods"), "{\"date\":\"" + day + "\",\"meal\":\"SNACK\",\"name\":\"  Trà   sữa \"}", 200);
        assertThat(d.at("/items/0/name").asText()).isEqualTo("Trà sữa");
        assertThat(d.at("/items/0/kcal").isNumber()).isFalse();
        assertThat(d.at("/total/kcal").decimalValue()).isZero();

        // Bỏ trống kcal thì tính từ macro: 4*20 + 4*50 + 9*10 = 370
        d = call(a, post("/api/extra-foods"),
                "{\"date\":\"" + day + "\",\"meal\":\"LUNCH\",\"name\":\"Phở bò\",\"protein\":20,\"carbs\":50,\"fat\":10}", 200);
        assertThat(d.get("items").size()).isEqualTo(2);
        assertThat(d.at("/items/1/kcal").decimalValue()).isEqualByComparingTo("370");
        assertThat(d.at("/total/protein").decimalValue()).isEqualByComparingTo("20");
        long pho = d.at("/items/1/id").asLong();

        // Có kcal thì giữ nguyên số đã nhập
        d = call(a, put("/api/extra-foods/" + pho),
                "{\"date\":\"" + day + "\",\"meal\":\"DINNER\",\"name\":\"Phở bò\",\"kcal\":450,\"protein\":25}", 200);
        assertThat(d.at("/items/1/kcal").decimalValue()).isEqualByComparingTo("450");
        assertThat(d.at("/items/1/meal").asText()).isEqualTo("DINNER");
        assertThat(d.at("/total/kcal").decimalValue()).isEqualByComparingTo("450");

        // Chuyển sang ngày khác: ngày cũ không còn món đó
        d = call(a, put("/api/extra-foods/" + pho),
                "{\"date\":\"" + other + "\",\"meal\":\"DINNER\",\"name\":\"Phở bò\",\"kcal\":450}", 200);
        assertThat(d.get("items").size()).isEqualTo(1);
        assertThat(call(a, get("/api/extra-foods?date=" + other), null, 200).get("items").size()).isEqualTo(1);

        // Gợi ý gần đây: mỗi tên một lần, mới nhất trước
        call(a, post("/api/extra-foods"), "{\"date\":\"" + day + "\",\"meal\":\"SNACK\",\"name\":\"trà sữa\",\"kcal\":300}", 200);
        JsonNode recent = call(a, get("/api/extra-foods/recent"), null, 200);
        assertThat(recent.size()).isEqualTo(2);
        assertThat(recent.at("/0/name").asText()).isEqualTo("trà sữa");
        assertThat(recent.at("/0/kcal").decimalValue()).isEqualByComparingTo("300");

        // Dữ liệu sai
        call(a, post("/api/extra-foods"), "{\"date\":\"" + day + "\",\"meal\":\"SNACK\",\"name\":\"   \"}", 400);
        call(a, post("/api/extra-foods"), "{\"date\":\"" + day + "\",\"meal\":\"SNACK\",\"name\":\"Bánh\",\"kcal\":-5}", 400);

        // Người khác không thấy, không sửa/xóa được
        String b = register();
        assertThat(call(b, get("/api/extra-foods?date=" + other), null, 200).get("items").size()).isZero();
        call(b, delete("/api/extra-foods/" + pho), null, 404);

        d = call(a, delete("/api/extra-foods/" + pho), null, 200);
        assertThat(d.get("date").asText()).isEqualTo(other);
        assertThat(d.get("items").size()).isZero();
    }
}

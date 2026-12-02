package app.trzosik;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * A tiny browser for MockMvc: keeps cookies between requests and sends the
 * XSRF-TOKEN cookie back as the X-XSRF-TOKEN header, like Angular does.
 */
public final class Browser {

    private static final ObjectMapper JSON = new ObjectMapper();

    public record Response(int status, JsonNode body, MockHttpServletResponse raw) {
        public String error() {
            return body == null ? null : body.path("error").asText(null);
        }
    }

    private final MockMvc mvc;
    private final Map<String, Cookie> cookies = new LinkedHashMap<>();
    private boolean sendCsrf = true;

    public Browser(MockMvc mvc) {
        this.mvc = mvc;
    }

    public Browser withoutCsrfHeader() {
        sendCsrf = false;
        return this;
    }

    public Response get(String url) throws Exception {
        return perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(url));
    }

    public Response post(String url, Object body) throws Exception {
        return send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url), body);
    }

    public Response put(String url, Object body) throws Exception {
        return send(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(url), body);
    }

    private Response send(MockHttpServletRequestBuilder builder, Object body) throws Exception {
        MockHttpServletRequestBuilder req = builder
                .contentType(MediaType.APPLICATION_JSON)
                .content(body == null ? "{}" : JSON.writeValueAsString(body));
        if (sendCsrf) {
            if (!cookies.containsKey("XSRF-TOKEN")) {
                get("/api/auth/state");
            }
            req.header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN").getValue());
        }
        return perform(req);
    }

    /** A multipart upload with one file field, like the import screen sends it. */
    public Response upload(String url, String field, String filename, byte[] content) throws Exception {
        var req = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(url)
                .file(new org.springframework.mock.web.MockMultipartFile(field, filename, "text/csv", content));
        if (sendCsrf) {
            if (!cookies.containsKey("XSRF-TOKEN")) {
                get("/api/auth/state");
            }
            req.header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN").getValue());
        }
        return perform(req);
    }

    public Cookie cookie(String name) {
        return cookies.get(name);
    }

    private Response perform(MockHttpServletRequestBuilder req) throws Exception {
        if (!cookies.isEmpty()) {
            req.cookie(cookies.values().toArray(Cookie[]::new));
        }
        MockHttpServletResponse res = mvc.perform(req).andReturn().getResponse();
        for (Cookie c : res.getCookies()) {
            if (c.getMaxAge() == 0 || c.getValue() == null || c.getValue().isEmpty()) {
                cookies.remove(c.getName());
            } else {
                cookies.put(c.getName(), c);
            }
        }
        String text = res.getContentAsString();
        JsonNode body = text.isBlank() || !(text.trim().startsWith("{") || text.trim().startsWith("[")) ? null : JSON.readTree(text);
        return new Response(res.getStatus(), body, res);
    }
}

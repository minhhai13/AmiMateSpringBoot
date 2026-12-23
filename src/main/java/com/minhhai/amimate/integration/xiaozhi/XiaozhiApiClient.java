package com.minhhai.amimate.integration.xiaozhi;

import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.BadData;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.DeadlineReached;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.TokenRejected;
import com.minhhai.amimate.integration.xiaozhi.XiaozhiExceptions.Unavailable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriBuilder;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/** Không ghi log token, nội dung response hay message của exception, vì chúng có thể chứa lời của người dùng. */
@Component
public class XiaozhiApiClient implements XiaozhiClient {
    private static final Logger log = LoggerFactory.getLogger(XiaozhiApiClient.class);
    private static final int MAX_CONCURRENT = 4;
    private static final Duration PAUSE_AFTER_401 = Duration.ofSeconds(60);
    private static final Duration EXPIRY_WARNING = Duration.ofHours(24);

    /** Chỉ lệnh xóa phân biệt lỗi này; với lệnh đọc, nó vẫn là dữ liệu không dùng được. */
    private static class NotFound extends BadData {}

    private final RestClient http;
    private final ObjectMapper json;
    private final Clock clock;
    private final String token;
    /** null nếu không đọc được hạn; khi đó để Xiaozhi tự quyết định. */
    private final Instant tokenExpiresAt;
    private final Semaphore slots = new Semaphore(MAX_CONCURRENT, true);
    private volatile Instant pausedUntil = Instant.MIN;

    public XiaozhiApiClient(RestClient.Builder builder, ObjectMapper json, Clock clock,
                            @Value("${xiaozhi.api.base-url}") String baseUrl,
                            @Value("${xiaozhi.api.bearer-token:}") String token) {
        this.http = builder.baseUrl(baseUrl).build();
        this.json = json;
        this.clock = clock;
        this.token = usable(token.strip());
        this.tokenExpiresAt = expiryOf(this.token);
        warnAboutToken();
    }

    @Override
    public Page<Chat> listChats(long agentId, int page, Instant deadline) {
        return get(uri -> uri.path("/api/chats/list").queryParam("agentId", agentId), page, deadline,
                node -> new Chat(id(node), title(node.path("chat_summary")), msgCount(node), createdAt(node)));
    }

    @Override
    public Page<Message> listMessages(long chatId, int page, Instant deadline) {
        return get(uri -> uri.path("/api/chats/messages").queryParam("chatId", chatId).queryParam("order", "asc"),
                page, deadline,
                node -> new Message(id(node), text(node, "role"), content(node), createdAt(node)));
    }

    @Override
    public void deleteChat(long agentId, long chatId, Instant deadline) {
        delete(uri -> uri.path("/api/agents/{agentId}/chats/{chatId}").build(agentId, chatId), deadline);
    }

    @Override
    public void deleteMemory(long agentId, long memoryId, Instant deadline) {
        delete(uri -> uri.path("/api/agents/{agentId}/memories/{memoryId}").build(agentId, memoryId), deadline);
    }

    @Override
    public List<Long> listMemoryIds(long agentId, Instant deadline) {
        JsonNode data = successful(request(HttpMethod.GET,
                uri -> uri.path("/api/agents/{agentId}/memories").build(agentId), deadline)).path("data");
        JsonNode profile = data.path("profile");
        JsonNode context = data.path("context");
        JsonNode enabled = data.path("memoryEnabled");
        if (enabled.isBoolean() && !enabled.booleanValue() && !profile.isArray() && !context.isArray()) return List.of();
        require(profile.isArray(), "profile");
        require(context.isArray(), "context");
        // Lệch nghĩa là Xiaozhi có thêm nhóm trí nhớ mà ta chưa biết; bỏ sót thì trí nhớ của chủ cũ còn lại.
        JsonNode count = data.path("count");
        require(count.isInt() && count.intValue() == profile.size() + context.size(), "count");
        List<Long> ids = new ArrayList<>();
        for (JsonNode node : profile) ids.add(id(node));
        for (JsonNode node : context) ids.add(id(node));
        return List.copyOf(ids);
    }

    private void delete(Function<UriBuilder, URI> uri, Instant deadline) {
        try {
            successful(request(HttpMethod.DELETE, uri, deadline));
        } catch (NotFound e) {
            // Đã bị xóa từ trước.
        }
    }

    private <T> Page<T> get(Function<UriBuilder, UriBuilder> path, int page, Instant deadline,
                            Function<JsonNode, T> mapper) {
        return parse(request(HttpMethod.GET,
                uri -> path.apply(uri).queryParam("page", page).queryParam("pageSize", PAGE_SIZE).build(), deadline), mapper);
    }

    private byte[] request(HttpMethod method, Function<UriBuilder, URI> uri, Instant deadline) {
        checkToken();
        waitForSlot(deadline);
        try {
            checkToken();   // có thể vừa bị từ chối trong lúc chờ
            return send(method, uri);
        } finally {
            slots.release();
        }
    }

    private void waitForSlot(Instant deadline) {
        long millis = Duration.between(clock.instant(), deadline).toMillis();
        try {
            if (millis <= 0 || !slots.tryAcquire(millis, TimeUnit.MILLISECONDS)) {
                throw new DeadlineReached();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Unavailable();
        }
    }

    private byte[] send(HttpMethod method, Function<UriBuilder, URI> uri) {
        ResponseEntity<byte[]> response;
        try {
            response = http.method(method).uri(uri)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(h -> h.setBearerAuth(token))
                    .retrieve()
                    .toEntity(byte[].class);
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            log.warn("Xiaozhi trả mã {}", status);
            if (status == 401) {
                pausedUntil = clock.instant().plus(PAUSE_AFTER_401);
                throw new TokenRejected();
            }
            if (status == 404) throw new NotFound();
            throw status >= 500 || status == 429 || status == 408 ? new Unavailable() : new BadData();
        } catch (RuntimeException e) {
            // Bắt mọi lỗi: message có thể chứa cả header Authorization nên không được để lọt ra log chung.
            log.warn("Không gọi được Xiaozhi: {}", NestedExceptionUtils.getMostSpecificCause(e).getClass().getSimpleName());
            throw new Unavailable();
        }
        if (!response.getStatusCode().is2xxSuccessful()) {
            log.warn("Xiaozhi trả mã {}", response.getStatusCode().value());
            throw new BadData();
        }
        return response.getBody() == null ? new byte[0] : response.getBody();
    }

    private <T> Page<T> parse(byte[] body, Function<JsonNode, T> mapper) {
        JsonNode data = successful(body).path("data");
        JsonNode list = data.path("list");
        JsonNode total = data.path("pagination").path("total");
        require(list.isArray(), "list");
        require(total.isInt() && total.intValue() >= 0, "total");
        List<T> items = new ArrayList<>(list.size());
        for (JsonNode node : list) items.add(mapper.apply(node));
        return new Page<>(List.copyOf(items), total.intValue());
    }

    private JsonNode successful(byte[] body) {
        try {
            JsonNode root = json.readTree(body);
            require(root.path("success").asBoolean(false), "success");
            return root;
        } catch (JacksonException e) {
            throw badData("không phải JSON");
        }
    }

    private static long id(JsonNode node) {
        JsonNode id = node.path("id");
        require(id.isIntegralNumber() && id.canConvertToLong(), "id");
        return id.longValue();
    }

    private static Integer msgCount(JsonNode node) {
        JsonNode count = node.path("msg_count");
        return count.isInt() ? count.intValue() : null;
    }

    private static String title(JsonNode summary) {
        JsonNode title = summary.path("title");
        return title.isString() ? title.stringValue() : null;
    }

    private static String content(JsonNode node) {
        JsonNode content = node.path("content");
        return content.isNull() || content.isMissingNode() ? "" : text(node, "content");
    }

    private static Instant createdAt(JsonNode node) {
        try {
            return Instant.parse(text(node, "created_at"));
        } catch (DateTimeException e) {
            throw badData("created_at");
        }
    }

    private static String text(JsonNode node, String field) {
        require(node.path(field).isString(), field);
        return node.path(field).stringValue();
    }

    private static void require(boolean ok, String field) {
        if (!ok) throw badData(field);
    }

    private static BadData badData(String field) {
        log.warn("Response của Xiaozhi sai cấu trúc: {}", field);
        return new BadData();
    }

    private void checkToken() {
        Instant now = clock.instant();
        if (token.isEmpty() || now.isBefore(pausedUntil) || (tokenExpiresAt != null && !now.isBefore(tokenExpiresAt))) {
            throw new TokenRejected();
        }
    }

    /** Token được dán tay mỗi tuần, dễ dính ký tự ẩn hoặc xuống dòng. Coi như thiếu token thay vì gửi đi. */
    private static String usable(String token) {
        if (token.chars().allMatch(c -> c > ' ' && c < 127)) return token;
        log.warn("XIAOZHI_BEARER_TOKEN có khoảng trắng hoặc ký tự lạ, hãy dán lại");
        return "";
    }

    private void warnAboutToken() {
        if (token.isEmpty()) {
            log.warn("Chưa cấu hình XIAOZHI_BEARER_TOKEN, không đồng bộ được chat");
        } else if (tokenExpiresAt != null && clock.instant().plus(EXPIRY_WARNING).isAfter(tokenExpiresAt)) {
            log.warn("Token Xiaozhi hết hạn lúc {}, cần thay sớm", tokenExpiresAt);
        }
    }

    private Instant expiryOf(String token) {
        try {
            JsonNode exp = json.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1])).path("exp");
            return exp.isIntegralNumber() ? Instant.ofEpochSecond(exp.longValue()) : null;
        } catch (RuntimeException e) {
            return null;
        }
    }
}

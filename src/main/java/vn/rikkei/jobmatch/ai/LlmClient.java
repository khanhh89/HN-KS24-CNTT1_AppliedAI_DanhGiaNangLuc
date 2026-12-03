package vn.rikkei.jobmatch.ai;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import vn.rikkei.jobmatch.common.BusinessException;

/**
 * Client gọi API Chat Completions kiểu OpenAI qua java.net.http.HttpClient.
 */
@Component
public class LlmClient {

    private static final Logger log = LoggerFactory.getLogger(LlmClient.class);
    private static final long MAX_RETRY_AFTER_MS = 3000L;
    private static final long DEFAULT_RETRY_AFTER_MS = 1000L;

    private final String baseUrl;
    private final String apiKey;
    private final String model;
    private final int timeoutSeconds;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public LlmClient(
            @Value("${llm.base-url}") String baseUrl,
            @Value("${llm.api-key:}") String apiKey,
            @Value("${llm.model}") String model,
            @Value("${llm.timeout-seconds:20}") int timeoutSeconds,
            ObjectMapper objectMapper) {
        String cleanUrl = baseUrl == null ? "" : baseUrl.trim();
        while (cleanUrl.endsWith("/")) {
            cleanUrl = cleanUrl.substring(0, cleanUrl.length() - 1);
        }
        this.baseUrl = cleanUrl;
        this.apiKey = apiKey == null ? "" : apiKey;
        this.model = model == null ? "" : model.trim();
        this.timeoutSeconds = Math.max(1, timeoutSeconds);
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(this.timeoutSeconds))
                .build();
    }

    public String getModel() {
        return model;
    }

    public String chat(String systemPrompt, String userPrompt) {
        if (baseUrl.isBlank()) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                    "Chưa cấu hình địa chỉ dịch vụ AI");
        }
        if (apiKey.isBlank()) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                    "Chưa cấu hình khóa truy cập dịch vụ AI");
        }
        String payload;
        try {
            Map<String, Object> body = Map.of(
                    "model", model,
                    "temperature", 0.2,
                    "response_format", Map.of("type", "json_object"),
                    "messages", List.of(
                            Map.of("role", "system", "content", systemPrompt),
                            Map.of("role", "user", "content", userPrompt)
                    )
            );
            payload = objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                    "Không tạo được yêu cầu gửi dịch vụ AI");
        }

        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/chat/completions"))
                .timeout(Duration.ofSeconds(timeoutSeconds))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = sendWithRetryOn429(request);
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            log.warn("LLM trả mã HTTP {}", response.statusCode());
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                    "Dịch vụ AI tạm thời không khả dụng");
        }

        try {
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            return content.isTextual() ? content.asText() : "";
        } catch (JsonProcessingException ex) {
            log.warn("Không đọc được cấu trúc phản hồi từ LLM");
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                    "Phản hồi từ dịch vụ AI không hợp lệ");
        }
    }

    private HttpResponse<String> sendWithRetryOn429(HttpRequest request) {
        HttpResponse<String> response = execute(request);
        if (response.statusCode() == 429) {
            long waitMs = parseRetryAfterMs(response);
            log.warn("LLM trả 429, chờ {} ms rồi thử lại một lần", waitMs);
            try {
                Thread.sleep(waitMs);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                        "Yêu cầu dịch vụ AI bị gián đoạn");
            }
            response = execute(request);
        }
        return response;
    }

    private HttpResponse<String> execute(HttpRequest request) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException ex) {
            log.warn("Gọi LLM quá thời gian chờ ({}s)", timeoutSeconds);
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                    "Dịch vụ AI quá thời gian phản hồi");
        } catch (IOException ex) {
            log.warn("Không kết nối được tới dịch vụ LLM: {}", ex.getClass().getSimpleName());
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                    "Không kết nối được dịch vụ AI");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "AI_UNAVAILABLE",
                    "Yêu cầu dịch vụ AI bị gián đoạn");
        }
    }

    private long parseRetryAfterMs(HttpResponse<String> response) {
        return response.headers().firstValue("Retry-After")
                .map(String::trim)
                .map(val -> {
                    try {
                        long seconds = Long.parseLong(val);
                        if (seconds <= 0) {
                            return 0L;
                        }
                        return Math.min(seconds * 1000L, MAX_RETRY_AFTER_MS);
                    } catch (NumberFormatException ex) {
                        return DEFAULT_RETRY_AFTER_MS;
                    }
                })
                .orElse(DEFAULT_RETRY_AFTER_MS);
    }
}

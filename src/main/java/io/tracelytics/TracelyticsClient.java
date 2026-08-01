package io.tracelytics;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

public class TracelyticsClient {
    private final String dsn;
    private final String endpoint;
    private final String environment;
    private final String release;
    private final boolean enabled;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public TracelyticsClient(String dsn, String endpoint, String environment, String release, boolean enabled) {
        this.dsn = dsn != null ? dsn : "";
        this.endpoint = endpoint != null ? endpoint : "http://localhost:8080/api/v1/store";
        this.environment = environment != null ? environment : "production";
        this.release = release != null ? release : "1.0.0";
        this.enabled = enabled;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        this.objectMapper = new ObjectMapper();
    }

    public String captureException(Throwable throwable, Map<String, Object> requestContext) {
        if (!enabled || dsn.isEmpty() || throwable == null) {
            return null;
        }

        try {
            List<Map<String, Object>> frames = new ArrayList<>();
            StackTraceElement[] stackTrace = throwable.getStackTrace();
            String culprit = "Application.java:1";

            for (StackTraceElement elem : stackTrace) {
                Map<String, Object> frame = new HashMap<>();
                frame.put("file", elem.getFileName() != null ? elem.getFileName() : "unknown");
                frame.put("abs_path", elem.getClassName());
                frame.put("line", elem.getLineNumber());
                frame.put("function", elem.getMethodName());
                frame.put("class", elem.getClassName());
                frames.add(frame);

                if ("Application.java:1".equals(culprit) && elem.getFileName() != null) {
                    culprit = elem.getFileName() + ":" + elem.getLineNumber();
                }
            }

            Map<String, Object> payload = new HashMap<>();
            payload.put("title", throwable.getClass().getSimpleName() + ": " + throwable.getMessage());
            payload.put("culprit", culprit);
            payload.put("severity", "critical");
            payload.put("type", "error");
            payload.put("environment", environment);
            payload.put("release", release);
            payload.put("timestamp", Instant.now().toString());
            payload.put("stacktrace", Map.of("frames", frames));
            payload.put("request_context", requestContext != null ? requestContext : Map.of());
            payload.put("tags", Map.of("platform", "java", "java_version", System.getProperty("java.version")));

            String jsonBody = objectMapper.writeValueAsString(payload);

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(endpoint))
                    .header("Authorization", "Bearer " + dsn)
                    .header("Content-Type", "application/json")
                    .header("X-Tracelytics-SDK", "tracelytics-java/1.0.0")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .timeout(Duration.ofSeconds(2))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 201) {
                Map<?, ?> resMap = objectMapper.readValue(response.body(), Map.class);
                if (resMap.get("data") instanceof Map<?, ?> dataMap) {
                    return (String) dataMap.get("event_id");
                }
            }
        } catch (Exception e) {
            System.err.println("[Tracelytics SDK Exception Report Failed] " + e.getMessage());
        }

        return null;
    }
}

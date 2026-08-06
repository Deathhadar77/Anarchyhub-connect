package org.anarchyhub.connect.core.http;

import com.google.gson.JsonObject;
import org.anarchyhub.connect.core.auth.Credential;
import org.anarchyhub.connect.core.json.Json;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Everything this mod knows about speaking HTTP to AnarchyHub.
 *
 * <p>Nothing above this class touches {@code java.net}, and nothing in this class touches
 * Minecraft. Every call returns a future that completes on a worker thread with an
 * {@link ApiResult}; no method here throws for a failed request, because the callers live on
 * the render thread where an escaping exception ends the game session.
 *
 * <h2>Quota</h2>
 * The API allows 300 requests per minute per token and reports the remaining budget on every
 * response, including failures. When a 429 arrives with {@code Retry-After}, this class
 * refuses further requests locally until that moment passes. Sending them anyway would not
 * get them served and would keep the window from ever resetting.
 *
 * <p>Failed authentications are counted separately by the server, 60 per minute per address,
 * and are checked before any database work. Obviously malformed tokens are therefore rejected
 * in {@link Credential#parse} rather than sent.
 */
public final class ApiTransport implements AutoCloseable {

    /** The documented ceiling on a JSON body. Checked locally so 413 is never provoked. */
    private static final int MAX_BODY_BYTES = 128 * 1024;
    /** Uploads are exempt from the JSON ceiling and carry their own, larger one. */
    private static final int MAX_UPLOAD_BYTES = 5 * 1024 * 1024;

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private final String baseUrl;
    private final HttpClient http;
    private final ExecutorService workers;

    private volatile RateLimitInfo lastRateLimit = RateLimitInfo.UNKNOWN;
    private volatile Instant refuseUntil = Instant.EPOCH;

    public ApiTransport(String baseUrl) {
        String trimmed = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        if (!trimmed.toLowerCase().startsWith("https://")) {
            // A bearer token sent over http is a token handed to anybody on the path.
            throw new IllegalArgumentException("The API base URL must be https.");
        }
        this.baseUrl = trimmed;

        ThreadFactory factory = new ThreadFactory() {
            private final AtomicInteger counter = new AtomicInteger(1);

            @Override
            public Thread newThread(Runnable runnable) {
                Thread thread = new Thread(runnable, "anarchyhub-api-" + counter.getAndIncrement());
                // Daemon so a request in flight can never hold Minecraft open on quit.
                thread.setDaemon(true);
                return thread;
            }
        };
        this.workers = Executors.newFixedThreadPool(3, factory);
        this.http = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .executor(workers)
                .build();
    }

    public String baseUrl() {
        return baseUrl;
    }

    /** The most recent quota snapshot, for the meter in Settings. */
    public RateLimitInfo lastRateLimit() {
        return lastRateLimit;
    }

    /** How long until this client will send again, after a 429. Zero when free to send. */
    public Duration cooldown() {
        Duration remaining = Duration.between(Instant.now(), refuseUntil);
        return remaining.isNegative() ? Duration.ZERO : remaining;
    }

    public boolean coolingDown() {
        return !cooldown().isZero();
    }

    public CompletableFuture<ApiResult<JsonObject>> get(Credential credential, String path,
                                                        Map<String, String> query) {
        HttpRequest.Builder builder = base(credential, path, query).GET();
        return send(builder.build());
    }

    public CompletableFuture<ApiResult<JsonObject>> patch(Credential credential, String path,
                                                          String jsonBody) {
        byte[] body = jsonBody.getBytes(StandardCharsets.UTF_8);
        if (body.length > MAX_BODY_BYTES) {
            return CompletableFuture.completedFuture(ApiResult.failure(
                    ApiErrorKind.TOO_LARGE, 413,
                    "That is too long to send. The limit is 128 kB.", lastRateLimit));
        }
        HttpRequest request = base(credential, path, Map.of())
                // Checked by the server before the body is read; omitting it is a 415.
                .header("Content-Type", "application/json")
                .method("PATCH", HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        return send(request);
    }

    public CompletableFuture<ApiResult<JsonObject>> post(Credential credential, String path,
                                                         String jsonBody) {
        byte[] body = jsonBody.getBytes(StandardCharsets.UTF_8);
        if (body.length > MAX_BODY_BYTES) {
            return CompletableFuture.completedFuture(ApiResult.failure(
                    ApiErrorKind.TOO_LARGE, 413,
                    "That is too long to send. The limit is 128 kB.", lastRateLimit));
        }
        HttpRequest request = base(credential, path, Map.of())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        return send(request);
    }

    /**
     * Uploads raw bytes, for images.
     *
     * <p>The file is the entire body rather than a multipart form. The server decides the
     * real format from the bytes and refuses a declared type that disagrees with them, so the
     * content type here is a claim being checked rather than the answer.
     */
    public CompletableFuture<ApiResult<JsonObject>> postBytes(Credential credential, String path,
                                                              byte[] body, String contentType) {
        if (body.length > MAX_UPLOAD_BYTES) {
            return CompletableFuture.completedFuture(ApiResult.failure(
                    ApiErrorKind.TOO_LARGE, 413,
                    "That image is over the 5 MB limit.", lastRateLimit));
        }
        HttpRequest request = base(credential, path, Map.of())
                .header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                .build();
        return send(request);
    }

    private HttpRequest.Builder base(Credential credential, String path, Map<String, String> query) {
        return HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + path + encodeQuery(query)))
                .timeout(REQUEST_TIMEOUT)
                .header("Authorization", credential.headerValue())
                .header("Accept", "application/json")
                .header("User-Agent", "AnarchyHubConnect/1.0 (Minecraft mod)");
    }

    private CompletableFuture<ApiResult<JsonObject>> send(HttpRequest request) {
        Duration wait = cooldown();
        if (!wait.isZero()) {
            // Refused here rather than sent: the window cannot reset while it is being spent.
            return CompletableFuture.completedFuture(ApiResult.failure(
                    ApiErrorKind.RATE_LIMITED, 429,
                    "Rate limited. Try again in " + Math.max(1, wait.toSeconds()) + "s.",
                    lastRateLimit));
        }

        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .handle((response, thrown) -> {
                    if (thrown != null) {
                        return ApiResult.<JsonObject>networkFailure(describeNetworkFailure(thrown));
                    }
                    return interpret(response);
                });
    }

    private ApiResult<JsonObject> interpret(HttpResponse<String> response) {
        RateLimitInfo limit = RateLimitInfo.from(response.headers());
        if (limit.known()) {
            lastRateLimit = limit;
        }

        int status = response.statusCode();
        if (status == 429) {
            Duration retry = limit.retryAfter();
            // Default to the remainder of a minute when the server did not say.
            refuseUntil = Instant.now().plus(retry.isZero() ? Duration.ofSeconds(30) : retry);
        }

        JsonObject body;
        try {
            body = Json.parseObject(response.body());
        } catch (Json.JsonShapeException e) {
            // A gateway or captive portal answering instead of AnarchyHub lands here.
            return ApiResult.failure(ApiErrorKind.MALFORMED_RESPONSE, status,
                    "AnarchyHub sent something this mod could not read.", limit);
        }

        boolean ok = Json.bool(body, "ok", false);
        if (!ok || status >= 400) {
            String message = Json.string(body, "error");
            if (message == null || message.isBlank()) {
                message = "Request failed with status " + status + ".";
            }
            return ApiResult.failure(ApiErrorKind.fromStatus(status), status, message, limit);
        }

        JsonObject data = Json.object(body, "data");
        if (data == null) {
            return ApiResult.failure(ApiErrorKind.MALFORMED_RESPONSE, status,
                    "AnarchyHub reported success but sent no data.", limit);
        }
        return ApiResult.success(data, limit);
    }

    private static String describeNetworkFailure(Throwable thrown) {
        Throwable cause = thrown.getCause() == null ? thrown : thrown.getCause();
        String type = cause.getClass().getSimpleName();
        if (type.contains("Timeout") || type.contains("HttpTimeout")) {
            return "AnarchyHub did not answer in time.";
        }
        if (type.contains("UnknownHost") || type.contains("ConnectException")) {
            return "Could not reach AnarchyHub. Check your internet connection.";
        }
        if (type.contains("SSL") || type.contains("Certificate")) {
            return "The secure connection to AnarchyHub could not be established.";
        }
        return "Could not reach AnarchyHub.";
    }

    /**
     * Builds a query string. Values are percent-encoded, so a search for a handle containing
     * a space or an ampersand cannot alter the request.
     */
    private static String encodeQuery(Map<String, String> query) {
        if (query == null || query.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> entry : query.entrySet()) {
            if (entry.getValue() == null || entry.getValue().isEmpty()) {
                continue;
            }
            out.append(out.isEmpty() ? '?' : '&')
                    .append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8))
                    .append('=')
                    .append(URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8));
        }
        return out.toString();
    }

    /** Query parameters in declaration order, skipping anything unset. */
    public static Map<String, String> query() {
        return new LinkedHashMap<>();
    }

    @Override
    public void close() {
        workers.shutdownNow();
    }
}

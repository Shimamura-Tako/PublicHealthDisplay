package dev.tako.publichealthdisplay;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.logging.Logger;

final class Sponsors {
    private static final URI SOURCE = URI.create(
            "https://raw.githubusercontent.com/Shimamura-Tako/PublicHealthDisplay/sponsors/sponsors.txt");
    private static final URI FALLBACK = URI.create(
            "https://api.github.com/repos/Shimamura-Tako/PublicHealthDisplay/contents/sponsors.txt?ref=sponsors");
    private static final long CACHE_NANOS = Duration.ofMinutes(30).toNanos();
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NORMAL).build();
    private final Logger logger;
    private long started;
    private CompletableFuture<List<String>> cached;

    Sponsors(Logger logger) {
        this.logger = logger;
    }

    CompletableFuture<List<String>> fetch() {
        return fetch(System.nanoTime(), this::download);
    }

    // Share the first request and its result, including failures, for the entire window.
    synchronized CompletableFuture<List<String>> fetch(long now, Supplier<CompletableFuture<List<String>>> download) {
        if (cached == null || now - started >= CACHE_NANOS) {
            started = now;
            cached = download.get();
        }
        return cached;
    }

    private CompletableFuture<List<String>> download() {
        return request(SOURCE, "text/plain").thenCompose(names ->
                names.isEmpty() ? request(FALLBACK, "application/vnd.github.raw+json")
                        : CompletableFuture.completedFuture(names));
    }

    private CompletableFuture<List<String>> request(URI source, String accept) {
        var request = HttpRequest.newBuilder(source).timeout(Duration.ofSeconds(8))
                .header("User-Agent", "PublicHealthDisplay").header("Accept", accept).GET().build();
        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> {
                    var result = names(response.statusCode(), response.body());
                    if (result.isEmpty()) {
                        logger.warning("No sponsors from " + source.getHost() + " (HTTP " + response.statusCode() + ")");
                    }
                    return result;
                })
                .exceptionally(error -> {
                    logger.warning("Sponsor request to " + source.getHost() + " failed: " + error);
                    return List.of();
                });
    }

    static List<String> names(int status, String body) {
        if (status != 200 || body == null) return List.of();
        if (body.startsWith("\ufeff")) body = body.substring(1);
        return body.lines()
                .filter(line -> !line.isBlank() && !line.startsWith("#"))
                .map(String::strip)
                .toList();
    }

    void close() {
        client.shutdownNow();
    }
}

package dev.tako.publichealthdisplay;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

final class Sponsors {
    private static final URI SOURCE = URI.create(
            "https://raw.githubusercontent.com/Shimamura-Tako/PublicHealthDisplay/sponsors/sponsors.txt");
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private CompletableFuture<List<String>> pending;

    // Concurrent commands share the request, but a later command reads the latest file.
    synchronized CompletableFuture<List<String>> fetch() {
        if (pending != null && !pending.isDone()) return pending;
        var request = HttpRequest.newBuilder(SOURCE).timeout(Duration.ofSeconds(8)).GET().build();
        pending = client.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                .thenApply(response -> names(response.statusCode(), response.body()))
                .exceptionally(error -> List.of());
        return pending;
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

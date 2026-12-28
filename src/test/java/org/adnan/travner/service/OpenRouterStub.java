package org.adnan.travner.service;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

/** A local stand-in for OpenRouter's {@code /chat/completions}: records requests, replies as told. */
final class OpenRouterStub {

    private final HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private volatile String lastBody;
    private volatile String lastAuthorization;
    private volatile int replyStatus = 200;
    private volatile String replyBody = answer("Visit Sylhet");

    private final Queue<Reply> onceReplies = new ConcurrentLinkedQueue<>();

    private record Reply(int status, String body) {
    }

    private OpenRouterStub(HttpServer server) {
        this.server = server;
        server.createContext("/chat/completions", exchange -> {
            requests.incrementAndGet();
            lastAuthorization = exchange.getRequestHeaders().getFirst("Authorization");
            lastBody = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            Reply once = onceReplies.poll();
            Reply reply = once != null ? once : new Reply(replyStatus, replyBody);
            byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(reply.status(), body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
    }

    static OpenRouterStub start() {
        try {
            return new OpenRouterStub(HttpServer.create(new InetSocketAddress("localhost", 0), 0));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** An OpenRouter chat completion whose answer is {@code content}. */
    static String answer(String content) {
        return "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"" + content + "\"}}]}";
    }

    String baseUrl() {
        return "http://localhost:" + server.getAddress().getPort();
    }

    void reply(int status, String body) {
        replyStatus = status;
        replyBody = body;
    }

    /** Replies this way to the next request only. */
    void replyOnce(int status, String body) {
        onceReplies.add(new Reply(status, body));
    }

    int requests() {
        return requests.get();
    }

    String lastBody() {
        return lastBody;
    }

    String lastAuthorization() {
        return lastAuthorization;
    }

    void stop() {
        server.stop(0);
    }
}

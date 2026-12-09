package com.causa.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Minimal MCP server over streamable HTTP for tests. Bound to loopback on a free port.
 * Advertises the given tools and answers every {@code tools/call} with a fixed text.
 */
public final class FakeMcpServer implements AutoCloseable {

    public record Call(String method, String authorization, String toolName) {}

    private static final ObjectMapper JSON = new ObjectMapper();

    private final HttpServer server;
    private final List<String> tools;
    private final List<Call> calls = new CopyOnWriteArrayList<>();

    public FakeMcpServer(String... tools) {
        this.tools = List.of(tools);
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/mcp", exchange -> {
            JsonNode request = JSON.readTree(exchange.getRequestBody());
            String method = request.path("method").asText();
            String tool = request.path("params").path("name").asText(null);
            calls.add(new Call(method, exchange.getRequestHeaders().getFirst("Authorization"), tool));

            if (!request.has("id")) {
                exchange.sendResponseHeaders(202, -1);
                exchange.close();
                return;
            }
            byte[] body = JSON.writeValueAsBytes(response(request, method));
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    private ObjectNode response(JsonNode request, String method) {
        ObjectNode result = JSON.createObjectNode();
        switch (method) {
            case "initialize" -> {
                result.put("protocolVersion", request.path("params").path("protocolVersion").asText());
                result.putObject("capabilities").putObject("tools");
                result.putObject("serverInfo").put("name", "fake").put("version", "1");
            }
            case "tools/list" -> {
                ArrayNode array = result.putArray("tools");
                for (String name : tools) {
                    ObjectNode t = array.addObject();
                    t.put("name", name).put("description", name);
                    t.putObject("inputSchema").put("type", "object");
                }
            }
            case "tools/call" -> result.putArray("content").addObject().put("type", "text").put("text", "result-of-" + request.path("params").path("name").asText());
            default -> {
            }
        }
        ObjectNode out = JSON.createObjectNode();
        out.put("jsonrpc", "2.0");
        out.set("id", request.get("id"));
        out.set("result", result);
        return out;
    }

    public String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/mcp";
    }

    public List<Call> calls() {
        return List.copyOf(calls);
    }

    public List<String> toolCallsMade() {
        return calls.stream().filter(c -> "tools/call".equals(c.method())).map(Call::toolName).toList();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}

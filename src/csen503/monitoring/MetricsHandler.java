package csen503.monitoring;

import csen503.http.SseHandler;
import csen503.websocket.ConnectionManager;
import io.javalin.config.JavalinConfig;

public class MetricsHandler {

    private final ServerMetrics metrics;
    private final ConnectionManager connections;
    private final SseHandler sse;

    public MetricsHandler(ServerMetrics metrics,
                          ConnectionManager connections,
                          SseHandler sse) {

        this.metrics = metrics;
        this.connections = connections;
        this.sse = sse;
    }

    public void register(JavalinConfig config) {

        config.routes.get("/api/metrics", ctx -> {

            int wsClients = connections.activeCount();
            int sseClients = sse.activeCount();

            long httpMessages = metrics.getHttpMessages();
            long wsMessages = metrics.getWebSocketMessages();
            long uptime = metrics.getUptimeSeconds();
            double rate = metrics.getMessagesPerSecond();

            String json = "{"
                    + "\"webSocketClients\":" + wsClients
                    + ",\"sseClients\":" + sseClients
                    + ",\"totalConnections\":" + (wsClients + sseClients)
                    + ",\"httpMessages\":" + httpMessages
                    + ",\"webSocketMessages\":" + wsMessages
                    + ",\"totalMessages\":" + (httpMessages + wsMessages)
                    + ",\"messagesPerSecond\":" + rate
                    + ",\"uptimeSeconds\":" + uptime
                    + "}";

            ctx.header("Cache-Control", "no-store");
            ctx.contentType("application/json");
            ctx.result(json);
        });
    }
}
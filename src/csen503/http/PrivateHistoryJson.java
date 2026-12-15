package csen503.http;

import csen503.repository.PrivateConversation;
import csen503.service.PrivateMessagingService;
import csen503.websocket.MessageEventJson;
import java.util.List;

/** Framework-free, shared JSON serialization for the Student 3 frontend handoff. */
public final class PrivateHistoryJson {
    private PrivateHistoryJson() {}

    public static String conversations(List<PrivateConversation> items) {
        StringBuilder json = new StringBuilder("{\"conversations\":[");
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) json.append(',');
            PrivateConversation item = items.get(i);
            json.append("{\"conversationId\":").append(item.conversationId())
                .append(",\"otherUserId\":").append(item.otherUserId())
                .append(",\"otherUsername\":").append(nullable(item.otherUsername()))
                .append(",\"otherDisplayName\":").append(nullable(item.otherDisplayName()))
                .append('}');
        }
        return json.append("]}").toString();
    }

    public static String history(PrivateMessagingService.HistoryPage page) {
        StringBuilder json = new StringBuilder("{\"conversationId\":")
                .append(page.conversationId()).append(",\"messages\":[");
        for (int i = 0; i < page.messages().size(); i++) {
            if (i > 0) json.append(',');
            json.append(MessageEventJson.messageJson(page.messages().get(i)));
        }
        return json.append("],\"nextAfterId\":").append(page.nextAfterId())
                .append(",\"hasMore\":").append(page.hasMore()).append('}').toString();
    }

    private static String nullable(String value) {
        return value == null ? "null" : MessageEventJson.jsonString(value);
    }
}

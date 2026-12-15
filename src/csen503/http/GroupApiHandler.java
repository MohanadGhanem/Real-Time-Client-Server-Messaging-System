package csen503.http;

import csen503.model.ChatMessage;
import csen503.model.Group;
import csen503.service.GroupManagement;
import csen503.service.GroupMessagingService;
import csen503.service.GroupSendResult;
import csen503.service.NotAuthorizedException;
import csen503.service.SyncResult;
import csen503.service.SyncService;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Student 3: ALL the logic of the group / sync HTTP endpoints, with no web
 * framework in it. It takes plain strings in and returns a plain Response, so it
 * can be tested without a server, and Javalin (GroupHttpApi) or any other adapter
 * just passes the request through.
 *
 * TEMPORARY: the caller is identified by a "userId" parameter. That is NOT safe
 * (anyone can type any id). When login exists, take the id from the authenticated
 * session instead and delete the userId parameter.
 *
 *   POST /api/groups            userId, name, members=2,3,4        create a group
 *   GET  /api/groups            userId                             list my groups
 *   POST /api/groups/add        userId, groupId, memberId          admin adds a member
 *   POST /api/groups/remove     userId, groupId, memberId          admin removes / member leaves
 *   POST /api/groups/messages   userId, sender, groupId, clientMessageId, text
 *   GET  /api/groups/sync       userId, cursors=1000:12,1001:0     what did I miss?
 */
public final class GroupApiHandler {
    /** What to send back: HTTP status, content type, body. */
    public record Response(int status, String contentType, String body) {}

    private static final String JSON = "application/json; charset=UTF-8";
    private static final String TEXT = "text/plain; charset=UTF-8";

    private final GroupManagement groups;
    private final GroupMessagingService messaging;
    private final SyncService sync;

    public GroupApiHandler(GroupManagement groups, GroupMessagingService messaging, SyncService sync) {
        this.groups = groups;
        this.messaging = messaging;
        this.sync = sync;
    }

    /** method is "GET" or "POST"; rawQuery is the part after "?" (still URL-encoded, may be null). */
    public Response handle(String method, String path, String rawQuery, String contentType, String body) {
        return handle(method, path, rawQuery, contentType, body, null, null);
    }

    /** Authenticated HTTP adapter supplies a trusted actor, overriding any caller-supplied IDs. */
    public Response handle(String method, String path, String rawQuery, String contentType, String body,
                           Long verifiedUserId, String verifiedDisplayName) {
        try {
            Map<String, String> p = params(method, rawQuery, contentType, body);
            if (verifiedUserId != null) {
                p.put("userId", Long.toString(verifiedUserId));
                p.put("sender", verifiedDisplayName);
            }
            long user = number(p, "userId");

            if (path.equals("/api/groups") && method.equals("GET")) {
                return json(200, groupListJson(groups.groupsOf(user)));
            } else if (path.equals("/api/groups") && method.equals("POST")) {
                Group g = groups.createGroup(user, p.getOrDefault("name", ""), numberList(p.get("members")));
                return json(201, groupJson(g));
            } else if (path.equals("/api/groups/add") && method.equals("POST")) {
                return json(200, groupJson(groups.addMember(user, number(p, "groupId"), number(p, "memberId"))));
            } else if (path.equals("/api/groups/remove") && method.equals("POST")) {
                return json(200, groupJson(groups.removeMember(user, number(p, "groupId"), number(p, "memberId"))));
            } else if (path.equals("/api/groups/messages") && method.equals("POST")) {
                GroupSendResult r = messaging.send(number(p, "groupId"), user, p.getOrDefault("sender", ""),
                    p.getOrDefault("clientMessageId", ""), p.getOrDefault("text", ""));
                return json(r.duplicate() ? 200 : 201, "{\"saved\":true,\"duplicate\":" + r.duplicate()
                    + ",\"message\":" + messageJson(r.message()) + ",\"recipients\":" + idList(r.recipients()) + "}");
            } else if (path.equals("/api/groups/sync") && method.equals("GET")) {
                return json(200, syncJson(sync.syncAll(user, cursors(p.get("cursors")))));
            }
            return new Response(404, TEXT, "Not found");
        } catch (NotAuthorizedException e) {
            return new Response(403, TEXT, e.getMessage());
        } catch (IllegalArgumentException e) {
            return new Response(400, TEXT, e.getMessage());
        } catch (RuntimeException e) {
            e.printStackTrace();
            return new Response(500, TEXT, "Server error");
        }
    }

    private static Response json(int status, String body) { return new Response(status, JSON, body); }

    // ---- request parsing -------------------------------------------------------

    private static Map<String, String> params(String method, String rawQuery, String contentType, String body) {
        Map<String, String> p = new HashMap<>();
        parseInto(p, rawQuery);
        if (method.equals("POST")) {
            if (contentType == null || !contentType.toLowerCase(Locale.ROOT).startsWith("application/x-www-form-urlencoded"))
                throw new IllegalArgumentException("Expected URL-encoded form data");
            if (body == null) body = "";
            if (body.getBytes(StandardCharsets.UTF_8).length > 8192) throw new IllegalArgumentException("Request too large");
            parseInto(p, body);
        }
        return p;
    }

    private static void parseInto(Map<String, String> into, String raw) {
        if (raw == null || raw.isEmpty()) return;
        for (String item : raw.split("&")) {
            String[] bits = item.split("=", 2);
            if (bits.length == 2) into.put(URLDecoder.decode(bits[0], StandardCharsets.UTF_8),
                                           URLDecoder.decode(bits[1], StandardCharsets.UTF_8));
        }
    }

    private static long number(Map<String, String> p, String key) {
        String v = p.get(key);
        if (v == null) throw new IllegalArgumentException("Missing parameter: " + key);
        try { return Long.parseLong(v.trim()); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("Parameter " + key + " must be a number"); }
    }

    private static List<Long> numberList(String raw) {
        List<Long> out = new ArrayList<>();
        if (raw == null || raw.isBlank()) return out;
        for (String s : raw.split(",")) {
            try { out.add(Long.parseLong(s.trim())); }
            catch (NumberFormatException e) { throw new IllegalArgumentException("members must be numbers like 2,3,4"); }
        }
        return out;
    }

    /** "1000:12,1001:0" -> {1000=12, 1001=0}. Empty/missing means "I have nothing yet". */
    private static Map<Long, Long> cursors(String raw) {
        Map<Long, Long> out = new HashMap<>();
        if (raw == null || raw.isBlank()) return out;
        for (String pair : raw.split(",")) {
            String[] kv = pair.split(":");
            if (kv.length != 2) throw new IllegalArgumentException("cursors must look like 1000:12,1001:0");
            try { out.put(Long.parseLong(kv[0].trim()), Long.parseLong(kv[1].trim())); }
            catch (NumberFormatException e) { throw new IllegalArgumentException("cursors must look like 1000:12,1001:0"); }
        }
        return out;
    }

    // ---- JSON output -----------------------------------------------------------

    private static String groupJson(Group g) {
        return "{\"id\":" + g.id() + ",\"name\":\"" + esc(g.name()) + "\",\"adminId\":" + g.adminId()
            + ",\"conversationId\":" + g.conversationId() + ",\"members\":" + idList(new ArrayList<>(g.members())) + "}";
    }

    private static String groupListJson(List<Group> list) {
        StringBuilder b = new StringBuilder("{\"groups\":[");
        for (int i = 0; i < list.size(); i++) { if (i > 0) b.append(','); b.append(groupJson(list.get(i))); }
        return b.append("]}").toString();
    }

    private static String messageJson(ChatMessage m) {
        return "{\"id\":" + m.id() + ",\"conversationId\":" + m.conversationId()
            + ",\"senderUserId\":" + m.senderUserId()
            + ",\"sender\":\"" + esc(m.sender()) + "\",\"text\":\"" + esc(m.text())
            + "\",\"clientMessageId\":" + (m.clientMessageId() == null ? "null" : "\"" + esc(m.clientMessageId()) + "\"")
            + ",\"createdAt\":\"" + esc(m.createdAt()) + "\"}";
    }

    private static String syncJson(List<SyncResult> results) {
        StringBuilder b = new StringBuilder("{\"conversations\":[");
        for (int i = 0; i < results.size(); i++) {
            SyncResult r = results.get(i);
            if (i > 0) b.append(',');
            b.append("{\"conversationId\":").append(r.conversationId()).append(",\"latestId\":").append(r.latestId())
             .append(",\"messages\":[");
            for (int j = 0; j < r.messages().size(); j++) {
                if (j > 0) b.append(',');
                b.append(messageJson(r.messages().get(j)));
            }
            b.append("]}");
        }
        return b.append("]}").toString();
    }

    private static String idList(List<Long> ids) {
        StringBuilder b = new StringBuilder("[");
        for (int i = 0; i < ids.size(); i++) { if (i > 0) b.append(','); b.append(ids.get(i)); }
        return b.append(']').toString();
    }

    /** JSON string escaping: quotes, backslashes, newlines, tabs and all control characters. */
    private static String esc(String s) {
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> { if (c < 32) b.append(String.format("\\u%04x", (int) c)); else b.append(c); }
            }
        }
        return b.toString();
    }
}

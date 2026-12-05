package csen503;

import csen503.websocket.ConnectionManager;
import java.util.ArrayList;
import java.util.List;

/** No network required: run via test-connections.bat or Maven. */
public final class ConnectionManagerSelfTest {
    public static void main(String[] args) {
        ConnectionManager manager = new ConnectionManager();
        List<String> messagesA = new ArrayList<>();
        List<String> messagesB = new ArrayList<>();
        List<String> messagesC = new ArrayList<>();

        manager.add("connection-A", "Ahmed", messagesA::add);
        manager.add("connection-B", "Sara", messagesB::add);
        manager.add("connection-C", "Ahmed", messagesC::add);
        check(manager.activeCount() == 3, "Three independent connections");
        check("Ahmed".equals(manager.find("connection-C").displayName()), "Same name can open second session");

        manager.broadcast("Hello everyone");
        check(messagesA.equals(List.of("Hello everyone")), "A received broadcast");
        check(messagesB.equals(List.of("Hello everyone")), "B received broadcast");
        check(messagesC.equals(List.of("Hello everyone")), "C received broadcast");

        manager.sendTo("connection-B", "Only for B");
        check(messagesA.size() == 1 && messagesC.size() == 1 && messagesB.size() == 2,
                "Direct send doesn't reach other clients");

        manager.remove("connection-B");
        check(manager.activeCount() == 2, "B disconnected");
        manager.broadcast("Message after B disconnects");
        check(messagesB.size() == 2 && messagesA.size() == 2 && messagesC.size() == 2,
                "Disconnected connection does not receive more messages");

        manager.add("broken", "Broken", text -> { throw new IllegalStateException("socket closed"); });
        manager.broadcast("still works");
        check(manager.activeCount() == 2, "Failed send removed without breaking others");
        check(messagesA.size() == 3 && messagesC.size() == 3, "Healthy clients still get message");

        System.out.println("PASS: connection registration, broadcast, direct send, disconnect and cleanup");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError("FAIL: " + message);
    }
}

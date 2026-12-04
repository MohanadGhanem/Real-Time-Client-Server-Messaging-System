package csen503;

import csen503.repository.InMemoryMessageRepository;
import csen503.service.ChatService;
import csen503.service.GroupChatService;
import java.util.List;

/** No JUnit or external dependencies needed for a first architecture test. */
public final class ArchitectureSelfTest {
    public static void main(String[] args) {
        GroupChatService fakeStudent3Module = (groupId, senderId) -> {
            if (groupId == 7 && senderId == 1) return List.of(2L, 3L);
            throw new IllegalArgumentException("Not a member");
        };
        ChatService chat = new ChatService(new InMemoryMessageRepository(), fakeStudent3Module);
        var saved = chat.sendDemoMessage("Student A", "Hello");
        require(saved.id() == 1, "message ID");
        require(chat.demoHistory().size() == 1, "message retrieval");
        require(chat.groupRecipients(7, 1).equals(List.of(2L, 3L)), "student 3 interface");
        System.out.println("PASS: saving, reading, and group service interface");
    }

    private static void require(boolean pass, String name) {
        if (!pass) throw new AssertionError(name + " failed");
    }
}

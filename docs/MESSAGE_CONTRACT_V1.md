# Shared ChatMessage contract — v1

Agreed Java record / message JSON structure for Student 1 WebSocket, Student 2 HTTP+SSE,
Student 3 group messaging and sync, and Student 4 SQL Server persistence. All transports
must reuse the same **stored** message; they do not allocate their own IDs.

```json
{
  "id": 101,
  "conversationId": 1000,
  "senderUserId": 1,
  "sender": "Ahmed",
  "text": "Hello everyone",
  "clientMessageId": "deviceA-message001",
  "createdAt": "2026-12-06T18:00:00Z"
}
```

| Field | Contract |
| --- | --- |
| `id` | Globally unique server-generated `long`, SQL Server `BIGINT`. Never supplied by a client. |
| `conversationId` | Server-defined `long` identifying the private/group conversation. |
| `senderUserId` | Verified numeric user ID (`long`). **Never trust an unverified browser-supplied user ID.** |
| `sender` | Display name used for presentation; not an authentication identity. |
| `text` | Original message text; group service currently accepts up to 2000 Java chars. |
| `clientMessageId` | Client-generated ID, max 64 Java chars for the current group service; reuse the identical ID on retry. |
| `createdAt` | Server-generated UTC timestamp encoded as an ISO 8601 string. |

**Message storage / retry key:** `(conversationId, senderUserId, clientMessageId)`.
A repeated send with the same key returns the original stored message and does not broadcast it again.
In the final SQL Server implementation add a unique constraint/index for this combination.
If a key is reused with different content the final API should reject the conflicting retry.

**Legacy demo compatibility:** The five-argument `new ChatMessage(id, conversationId, sender, text, createdAt)`
constructor is retained and sets `senderUserId=0L` and `clientMessageId=null`.
`0` means unauthenticated demo; JSON uses literal `null` for an absent retry ID.
Demo endpoints are not authenticated and must not be used for production/private/group permissions.

**Transport envelopes (unchanged):**
- `GET /api/messages`: `{"messages": [message, ...]}` (existing demo endpoint).
- WebSocket `/ws`: `{"type":"chat.message","message":message}` (existing public demo).
- `POST /api/groups/messages`: `{"saved":true,"duplicate":false,"message":message,"recipients":[2,3]}`.
- `GET /api/groups/sync`: `{"conversations":[{"conversationId":1000,"latestId":101,"messages":[message]}]}`.
- Student 2's SSE should deliver the **same message fields**, with the SSE envelope defined in a separate transport contract.

**Next integration tasks, not included in this migration:**
Authenticated WebSocket/HTTP/SSE user sessions, user-targeted delivery, persistent storage,
automatic client sync, private conversation membership, and moving away from the demo model.

When modifying any message field, update `ChatMessage.java`, both API serializers,
WebSocket event JSON, repository tests, and Student 4's database contract together.

## Student 1 Step 4 test-only transport extension

`/ws` remains the public plain-text demonstration. `/ws/user` accepts JSON:

- `private.send`: `recipientUserId`, `text`, `clientMessageId`.
- `group.send`: `groupId`, `text`, `clientMessageId`.

Both send operations ACK the sender using `{"type":"message.ack","kind":"private|group","duplicate":false,"message":message}`
and deliver `{"type":"chat.message","message":message}` to authorized
connected recipients. `type=system.error` handles invalid requests.
All messages use **the same seven-field stored ChatMessage** described above.
The URL user ID is a temporary, untrusted test identity. Real authenticated
sender IDs must come from login validation, not from the browser.
See `docs/STUDENT1_STEP4_USER_ROUTING.md` for examples and limitations.

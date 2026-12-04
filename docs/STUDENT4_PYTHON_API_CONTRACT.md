# Proposed Java <-> Python API contract (not implemented yet)

Student 4 runs Python/FastAPI listening on **127.0.0.1:8000** on the laptop.
Student 1's Java backend listens on **0.0.0.0:8080** for phones.
Only Java calls the Python internal API. Phones never need to call port 8000.

## Important: agree on these formats BEFORE implementing them
The current Phase 1 frontend uses `sender` (a nickname), `text` and
URL-encoded form data. The FINAL authenticated API below uses numeric IDs,
unique `clientMessageId` keys and JSON. These are two different stages;
the final contract is proposed and **has not been implemented**.

### Health
`GET http://127.0.0.1:8000/health`
Response: `200 {"status":"ok"}`

### Save a message (idempotently)
`POST http://127.0.0.1:8000/internal/messages`
Request (`Content-Type: application/json`):
```json
{
  "senderId": 1,
  "conversationId": 5,
  "clientMessageId": "deviceA-unique-001",
  "content": "Hello"
}
```
Success response (example):
```json
{
  "messageId": 101,
  "senderId": 1,
  "conversationId": 5,
  "content": "Hello",
  "createdAt": "2026-12-04T01:00:00Z"
}
```
DB should enforce a unique constraint on `(senderId, clientMessageId)` so
retrying the same send never creates a duplicate message. Java must store
before acknowledging or forwarding, and surface Python API failures.

### Fetch conversation history / catch up
`GET http://127.0.0.1:8000/internal/conversations/5/messages?afterId=100`
Response:
```json
{"messages":[{"messageId":101,"senderId":1,"conversationId":5,"content":"Hello","createdAt":"2026-12-04T01:00:00Z"}]}
```
IDs are ordered consistently; agree on pagination and ordering.

### Lookup group members
`GET http://127.0.0.1:8000/internal/groups/7/members`
Response: `{"userIds":[1,2,3]}`

### Accounts
Student 4 will define registration/login endpoints with Student 1.
Passwords must be hashed (never stored in plaintext).
Java should authenticate clients, authorize conversation/group access,
and protect Python internal endpoints from untrusted clients.

## Who calls which service?
- Java `ChatService` requests storage/history through `MessageRepository`.
- Student 1 later writes `PythonMessageRepository implements MessageRepository`
  (adapting the final JSON data model where necessary).
- Student 3's group module gets authorized group member IDs using Student 4's API.
- Student 2's HTTP+SSE and Student 1's WebSocket adapters use the same service layer.

**No Python service is required to run Phase 1.**

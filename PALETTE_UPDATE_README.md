# Linkline — New Palette + Minimal Entry Screens

This update changes only the browser interface. It preserves the Java server, SQL Server integration, REST/WebSocket/SSE routes, message history, automatic reconnection, and group/private messaging.

## Updated appearance

- Exact six-color palette: `#c6af2a`, `#84fcc4`, `#743d19`, `#57aaa0`, `#8dc5b9`, `#253649`.
- Login/registration: solid navy screen with only one centered account card. Registration shows display name and password confirmation.
- Protocol choice: solid navy screen with only one centered card containing WebSocket and HTTP + SSE options.
- Main chat: sage left sidebar, navy conversation area, teal header, mint outgoing bubbles, brown incoming bubbles, mustard active-chat accents.
- No calls, archive, left navigation rail, or profile page.

## Installation (recommended)

1. Open the folder containing your existing `pom.xml` and `run.bat`.
2. Back up or commit any uncommitted changes.
3. Extract `Linkline_New_Palette_Changed_Files.zip` into that project root and allow its `frontend/` files to replace their older counterparts.
4. If your project has tests, the provided `tests/linkline-frontend-contract.test.js` updates the palette assertion.
5. Restart the Java server (`.\run.bat`). Open `http://localhost:8080/` and use Ctrl + Shift + R to refresh cached CSS. On a phone, reload the page.

No database changes or new dependencies are required.

## Validation

- JavaScript syntax and frontend contract tests passed.
- Existing automated group scalability WebSocket and HTTP+SSE tests passed.
- CSS parsed successfully; browser screenshot verification was unavailable due to a browser navigation restriction in the test environment.
- Live SQL Server and multi-phone checks still need to be performed on your laptop.

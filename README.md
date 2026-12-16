## Running Linkline locally (Windows)

Linkline is a Java/Javalin real-time messaging application with WebSocket and HTTP + Server-Sent Events (SSE) modes. Both use the same SQL Server database, authentication and chat history. The frontend is served by the Java application; no separate frontend server is required.

### 1. Prerequisites

- [JDK 21](https://learn.microsoft.com/en-us/java/openjdk/download) (recommended development version).
- [Apache Maven](https://maven.apache.org/download.cgi), available on `PATH`.
- [Microsoft SQL Server](https://www.microsoft.com/en-us/sql-server/sql-server-downloads) (Express is sufficient for local use).
- [SQL Server Management Studio (SSMS)](https://learn.microsoft.com/en-us/ssms/install/install) or another SQL Server client to apply the schema.
- [Git](https://git-scm.com/downloads) if cloning the repository, and a web browser.
- Internet access on the first Maven build to download dependencies.

Verify Java and Maven in PowerShell:

```powershell
java -version
javac -version
mvn -version
```

### 2. Get the project

After the final version has been merged into `main`, clone it:

```powershell
git clone https://github.com/MohanadGhanem/Real-Time-Client-Server-Messaging-System.git
cd Real-Time-Client-Server-Messaging-System
```

If you already have the final project folder, open PowerShell in its root (the folder containing `pom.xml` and `run.bat`). Do not initialize a new Git repository inside an existing clone.

### 3. Set up SQL Server (first run only)

1. Install and start the local SQL Server instance. Enable SQL Server and Windows authentication (Mixed Mode) if using a SQL login.
2. In SQL Server Configuration Manager, enable TCP/IP for that instance. Configure a fixed TCP port (for example, `1433`) and restart the SQL Server service if settings were changed.
3. Connect through SSMS. Inspect `database/schema.sql` and create/select the database it expects before running the script. Apply the schema to a new database; do not reset an existing database containing messages unless you intend to delete its data.
4. Create a SQL login and grant it access to the application database with the permissions required by the application. Do not use or share administrator credentials for ordinary application operation.

### 4. Configure the database connection

Run these commands in PowerShell from the project root. Replace the database name, port, username and password with your local SQL Server settings. `network` and `1433` below are examples, not required names or ports.

```powershell
$env:CSEN503_STORAGE = "sqlserver"
$env:CSEN503_DB_URL = "jdbc:sqlserver://127.0.0.1:1433;databaseName=network;encrypt=true;trustServerCertificate=true"
$env:CSEN503_DB_USER = "YOUR_SQL_USERNAME"
$env:CSEN503_DB_PASSWORD = "YOUR_SQL_PASSWORD"
```

Keep real credentials out of source code, Git, screenshots and shared documents. These environment variables apply to the current PowerShell session; configure them again if you open a new session. The example certificate setting is intended for local development only.

### 5. Build and start the application

In the same PowerShell session:

```powershell
mvn clean compile
.\run.bat
```

The build should report `BUILD SUCCESS`. Keep the server terminal running and open [http://localhost:8080/](http://localhost:8080/) in your browser. Register an application account or log in, choose WebSocket or HTTP + SSE, and open or create a conversation. Press `Ctrl+C` in the server terminal to stop it.

### 6. Test with multiple devices or browser profiles

- On the server laptop, use `http://localhost:8080/`.
- On other devices connected to the same trusted Wi-Fi/LAN, run `ipconfig` on the server laptop to find its LAN IPv4 address, then open `http://<LAN-IP>:8080/` on the other devices. Do not use `localhost` on those devices.
- Allow incoming TCP port 8080 through Windows Firewall on the private network if necessary. Do not expose SQL Server to the client devices or the public Internet.
- Register/log in as distinct users on separate browser profiles, browsers or devices. Tabs in a single profile share the same login cookie.
- Verify private and group messages across WebSocket and HTTP + SSE, and check that messages persist after restarting the Java server and logging in again.

### 7. Test pages and developer checks

| Page | URL |
| --- | --- |
| Main application | `http://localhost:8080/` |
| WebSocket chat | `http://localhost:8080/chat.html?mode=ws` |
| HTTP + SSE chat | `http://localhost:8080/chat.html?mode=sse` |
| WebSocket demo | `http://localhost:8080/ws-test.html` |
| SSE demo | `http://localhost:8080/sse-test.html` |
| Performance benchmark | `http://localhost:8080/performance-test.html` |
| Group scalability benchmark | `http://localhost:8080/group-scalability-test.html` |

The demo pages are not substitutes for authenticated private/group chat testing. If running the SQL integration test, use a disposable development database only and set `CSEN503_SQL_TEST_CONFIRM=development` before invoking `test-sqlserver.bat`.

### Troubleshooting

| Problem | What to check |
| --- | --- |
| `java` or `mvn` not recognized | Install the tools and configure `JAVA_HOME` / `PATH`; reopen PowerShell. |
| SQL connection refused | SQL Server service, TCP/IP settings, port and JDBC URL. |
| SQL login failed | SQL login, password, Mixed Mode and database permissions. |
| Missing SQL tables | Apply `database/schema.sql` to the correct database. |
| Port 8080 already in use | Stop the other application using the port. |
| Other devices cannot connect | LAN IPv4 address, Wi-Fi routing and private-network firewall rules. |

For subsequent runs, start SQL Server, configure the four environment variables in the terminal, run `.\run.bat` and open the application URL. A fresh schema installation is not needed each time.

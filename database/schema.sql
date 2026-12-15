-- One-time step, run separately as an administrator:  CREATE DATABASE network;
USE network;
GO

-- 1. users
IF OBJECT_ID(N'dbo.users', N'U') IS NULL
CREATE TABLE dbo.users (
    user_id       BIGINT IDENTITY(1,1) PRIMARY KEY,
    username      NVARCHAR(32)  NOT NULL,
    display_name  NVARCHAR(24)  NOT NULL,
    password_hash VARCHAR(100)  NOT NULL,
    created_at    DATETIME2     NOT NULL DEFAULT SYSUTCDATETIME(),
    CONSTRAINT uq_users_username UNIQUE (username)
);
GO

-- 2. sessions
IF OBJECT_ID(N'dbo.sessions', N'U') IS NULL
CREATE TABLE dbo.sessions (
    session_id   BIGINT IDENTITY(1,1) PRIMARY KEY,
    user_id      BIGINT    NOT NULL REFERENCES dbo.users(user_id),
    token_hash   CHAR(64)  NOT NULL,
    created_at   DATETIME2 NOT NULL DEFAULT SYSUTCDATETIME(),
    last_seen_at DATETIME2 NOT NULL DEFAULT SYSUTCDATETIME(),
    expires_at   DATETIME2 NOT NULL,
    revoked_at   DATETIME2 NULL,
    CONSTRAINT uq_sessions_token UNIQUE (token_hash)
);
GO

-- 3. conversations
IF OBJECT_ID(N'dbo.conversations', N'U') IS NULL
CREATE TABLE dbo.conversations (
    conversation_id BIGINT IDENTITY(1,1) PRIMARY KEY,
    type            VARCHAR(10) NOT NULL,
    created_at      DATETIME2   NOT NULL DEFAULT SYSUTCDATETIME(),
    CONSTRAINT chk_conversation_type CHECK (type IN ('PUBLIC', 'PRIVATE', 'GROUP'))
);
GO

-- The public demo conversation (id 1 on a fresh database)
IF NOT EXISTS (SELECT 1 FROM dbo.conversations WHERE type = 'PUBLIC')
    INSERT INTO dbo.conversations (type) VALUES ('PUBLIC');
GO

-- 4. private_conversations
IF OBJECT_ID(N'dbo.private_conversations', N'U') IS NULL
CREATE TABLE dbo.private_conversations (
    conversation_id BIGINT PRIMARY KEY REFERENCES dbo.conversations(conversation_id),
    user1_id        BIGINT NOT NULL REFERENCES dbo.users(user_id),
    user2_id        BIGINT NOT NULL REFERENCES dbo.users(user_id),
    CONSTRAINT chk_private_sorted CHECK (user1_id < user2_id),
    CONSTRAINT uq_private_pair UNIQUE (user1_id, user2_id)
);
GO

-- 5. groups
IF OBJECT_ID(N'dbo.groups', N'U') IS NULL
CREATE TABLE dbo.[groups] (
    group_id        BIGINT IDENTITY(1,1) PRIMARY KEY,
    conversation_id BIGINT NOT NULL REFERENCES dbo.conversations(conversation_id),
    name            NVARCHAR(40) NOT NULL,
    admin_user_id   BIGINT NOT NULL REFERENCES dbo.users(user_id),
    created_at      DATETIME2 NOT NULL DEFAULT SYSUTCDATETIME(),
    CONSTRAINT uq_groups_conversation UNIQUE (conversation_id),
    CONSTRAINT chk_group_name CHECK (LEN(name) >= 1)
);
GO

-- 6. group_members
IF OBJECT_ID(N'dbo.group_members', N'U') IS NULL
CREATE TABLE dbo.group_members (
    group_id BIGINT NOT NULL REFERENCES dbo.[groups](group_id),
    user_id  BIGINT NOT NULL REFERENCES dbo.users(user_id),
    PRIMARY KEY (group_id, user_id)
);
GO

-- 7. messages
IF OBJECT_ID(N'dbo.messages', N'U') IS NULL
CREATE TABLE dbo.messages (
    id                BIGINT IDENTITY(1,1) PRIMARY KEY,
    conversation_id   BIGINT NOT NULL REFERENCES dbo.conversations(conversation_id),
    sender_user_id    BIGINT NULL REFERENCES dbo.users(user_id),  -- NULL = legacy demo
    sender            NVARCHAR(24)   NOT NULL,
    [text]            NVARCHAR(2000) NOT NULL,
    client_message_id NVARCHAR(64)   NULL,
    created_at        DATETIME2      NOT NULL DEFAULT SYSUTCDATETIME()
);
GO

-- Retry guard: one stored message per (conversation, sender, client id)
IF NOT EXISTS (SELECT 1 FROM sys.indexes
               WHERE name = N'uq_messages_retry'
                 AND object_id = OBJECT_ID(N'dbo.messages'))
CREATE UNIQUE INDEX uq_messages_retry
    ON dbo.messages (conversation_id, sender_user_id, client_message_id)
    WHERE client_message_id IS NOT NULL AND sender_user_id IS NOT NULL;
GO

-- Fast "everything after message X" lookups
IF NOT EXISTS (SELECT 1 FROM sys.indexes
               WHERE name = N'ix_messages_conv_id'
                 AND object_id = OBJECT_ID(N'dbo.messages'))
CREATE INDEX ix_messages_conv_id ON dbo.messages (conversation_id, id);
GO

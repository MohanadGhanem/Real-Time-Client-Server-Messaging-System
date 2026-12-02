                                                                 
																																																																																																																																																																																											CREATE DATABASE network;
GO
USE network;
CREATE TABLE users(
username varchar(20) primary key,
password varchar(100) not null);

CREATE TABLE groups(
group_id int identity(1,1) primary key,
name varchar(20) not null);

CREATE TABLE members(
group_id int,
username varchar(20),
primary key(group_id,username),
foreign key(group_id) REFERENCES groups,
foreign key(username) REFERENCES users);

CREATE TABLE messages(
msg_id int primary key identity(1,1),
sender varchar(20) not null,
content nvarchar(200) not null,
receiver varchar(20),
group_id int,
time datetime2 default CURRENT_TIMESTAMP,
foreign key(group_id) REFERENCES groups,
FOREIGN KEY(sender) REFERENCES users,
FOREIGN KEY(receiver) REFERENCES users,

CHECK (
    (receiver IS NOT NULL AND group_id IS NULL)
    OR
    (receiver IS NULL AND group_id IS NOT NULL)
));
GO
CREATE PROCEDURE register_user
    @username varchar(20),
    @password_hash varchar(100)
AS
BEGIN
    IF EXISTS (SELECT 1 FROM users WHERE username = @username)
        RETURN 1;   -- username already taken

    INSERT INTO users (username, password)
    VALUES (@username, @password_hash);

    RETURN 0;       -- success
END
GO
CREATE PROCEDURE save_message
    @sender varchar(20),
    @content varchar(200),
    @receiver varchar(20) = NULL,
    @group_id int = NULL,
    @msg_id int OUTPUT
AS
BEGIN
    SET @msg_id = NULL;

    -- 2: sender does not exist
    IF NOT EXISTS (SELECT 1 FROM users WHERE username = @sender)
        RETURN 2;

    -- 3: exactly one destination is required (receiver XOR group)
    IF (@receiver IS NULL AND @group_id IS NULL)
       OR (@receiver IS NOT NULL AND @group_id IS NOT NULL)
        RETURN 3;

    -- 1: receiver does not exist
    IF @receiver IS NOT NULL
       AND NOT EXISTS (SELECT 1 FROM users WHERE username = @receiver)
        RETURN 1;

    -- 1: group does not exist
    IF @group_id IS NOT NULL
       AND NOT EXISTS (SELECT 1 FROM groups WHERE group_id = @group_id)
        RETURN 1;

    -- 4: sender is not a member of the group
    IF @group_id IS NOT NULL
       AND NOT EXISTS (SELECT 1 FROM members
                       WHERE group_id = @group_id AND username = @sender)
        RETURN 4;

    INSERT INTO messages (sender, content, receiver, group_id)
    VALUES (@sender, @content, @receiver, @group_id);

    SET @msg_id = SCOPE_IDENTITY();
    RETURN 0;
END
GO
CREATE PROCEDURE create_group
    @name varchar(20),
    @creator varchar(20),
    @group_id int OUTPUT
AS
BEGIN
    SET XACT_ABORT ON;                                   -- [1]
    SET @group_id = NULL;

    IF @name IS NULL OR @name = ''         -- [2]
        RETURN 2;

    IF NOT EXISTS (SELECT 1 FROM users WHERE username = @creator)
        RETURN 1;

    BEGIN TRANSACTION;                                   -- [3]

    INSERT INTO groups (name) VALUES (@name);
    SET @group_id = SCOPE_IDENTITY();

    INSERT INTO members (group_id, username)
    VALUES (@group_id, @creator);

    COMMIT TRANSACTION;                                  -- [4]
    RETURN 0;
END
GO
CREATE PROCEDURE add_member
    @group_id int,
    @username varchar(20),
    @added_by varchar(20)
AS
BEGIN
    -- 1: group does not exist
    IF NOT EXISTS (SELECT 1 FROM groups WHERE group_id = @group_id)
        RETURN 1;

    -- 2: user to add does not exist
    IF NOT EXISTS (SELECT 1 FROM users WHERE username = @username)
        RETURN 2;

    -- 4: the person adding is not a member of this group
    IF NOT EXISTS (SELECT 1 FROM members
                   WHERE group_id = @group_id AND username = @added_by)
        RETURN 4;

    -- 3: user is already a member
    IF EXISTS (SELECT 1 FROM members
               WHERE group_id = @group_id AND username = @username)
        RETURN 3;

    INSERT INTO members (group_id, username)
    VALUES (@group_id, @username);

    RETURN 0;
END
PRAGMA journal_mode=DELETE;
CREATE TABLE jid (_id INTEGER PRIMARY KEY, raw_string TEXT NOT NULL);
CREATE TABLE chat (_id INTEGER PRIMARY KEY, jid_row_id INTEGER NOT NULL, subject TEXT);
CREATE TABLE message (
    _id INTEGER PRIMARY KEY,
    chat_row_id INTEGER NOT NULL,
    sender_jid_row_id INTEGER NOT NULL,
    timestamp INTEGER NOT NULL,
    text_data TEXT
);
CREATE TABLE message_media (
    message_row_id INTEGER PRIMARY KEY,
    file_path TEXT,
    mime_type TEXT
);
CREATE TABLE message_add_on (
    _id INTEGER PRIMARY KEY,
    message_row_id INTEGER NOT NULL,
    add_on_type INTEGER,
    caption TEXT
);
INSERT INTO jid VALUES (1, '5511999990001@s.whatsapp.net');
INSERT INTO jid VALUES (2, '5511999990002@s.whatsapp.net');
INSERT INTO chat VALUES (10, 1, 'UBack E2E Chat');
INSERT INTO message VALUES (1, 10, 1, 1717200000000, 'UBack E2E Message 1');
INSERT INTO message VALUES (2, 10, 2, 1717203600000, 'UBack E2E Message 2');
INSERT INTO message VALUES (3, 10, 1, 1717207200000, 'UBack E2E Message 3');
INSERT INTO message_media VALUES (2, 'Media/WhatsApp Images/IMG-E2E.jpg', 'image/jpeg');
INSERT INTO message_add_on VALUES (1, 2, 7, 'UBack E2E Add-On');

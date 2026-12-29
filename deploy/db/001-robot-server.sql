begin;
delete from chat_message;
delete from chat_session;

alter table chat_message drop column xiaozhi_message_id;
create index ix_chat_message_session on chat_message (session_id, id);

alter table chat_session
    drop column xiaozhi_chat_id,
    drop column downloaded,
    drop column remote_msg_count,
    add column session_key uuid not null,
    add column last_report_ms bigint default 0 not null,
    alter column message_count set default 0,
    alter column message_count set not null,
    add constraint uq_chat_session_key unique (session_key);
alter table chat_session rename column remote_created_at to started_at;
create index ix_chat_session_device on chat_session (device_id, id);

alter table device
    add column mac varchar(17),
    add column client_id uuid,
    add constraint uq_device_mac unique (mac);

create table erased_session (
    session_key uuid primary key,
    erased_at timestamp(6) with time zone not null
);
commit;

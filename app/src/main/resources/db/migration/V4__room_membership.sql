alter table rooms add column revision bigint not null default 0;
create index room_members_by_user on room_members (user_id);

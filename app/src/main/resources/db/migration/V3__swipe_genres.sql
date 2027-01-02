alter table swipes add column genre_ids varchar(200) not null default '';
create index swipes_by_user on swipes (user_id, id);

alter table swipes add column choice varchar(16);
update swipes set choice = case when liked then 'WANT' else 'NO' end;
alter table swipes alter column choice set not null;
alter table swipes drop column liked;

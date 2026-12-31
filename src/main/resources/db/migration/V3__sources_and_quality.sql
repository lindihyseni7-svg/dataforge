-- Where the data comes from: a file, an address, an API, a database, or two other datasets.
alter table datasets add column origin jsonb;
update datasets set origin = case when source_url is null then '{"kind": "FILE"}'::jsonb else jsonb_build_object('kind', 'ADDRESS', 'address', source_url) end;
alter table datasets alter column origin set not null;
alter table datasets drop column source_url;
-- The password or key of the source, encrypted with a key that is not in this database.
alter table datasets add column secret bytea;

-- The two datasets that are joined. They can be deleted, and then the joined one keeps its last table.
alter table datasets add column left_id uuid references datasets on delete set null;
alter table datasets add column right_id uuid references datasets on delete set null;
create index on datasets (left_id) where left_id is not null;
create index on datasets (right_id) where right_id is not null;

-- For the catalog.
alter table datasets add column description varchar(600) not null default '';
alter table datasets add column tags jsonb not null default '[]';
alter table datasets add column notes jsonb not null default '{}';
-- The columns of the file at the last good run, to see what changed since then.
alter table datasets add column known_columns jsonb;
-- A run with a lower score is stopped.
alter table datasets add column least_score int check (least_score between 1 and 100);
-- Makes the codes of hidden values different in every dataset.
alter table datasets add column salt bytea not null default decode(replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', ''), 'hex');

-- "content" is always a CSV table. For other formats the file as it came is kept too, to read another part of it.
alter table raw_files add column original bytea;
alter table raw_files add column format varchar(20) not null default 'CSV';
alter table raw_files add column part varchar(300);
alter table raw_files add column parts jsonb not null default '[]';

alter table runs add column score_before int;
alter table runs add column score_after int;

create table column_changes (
  id bigint generated always as identity primary key,
  dataset_id uuid not null references datasets on delete cascade,
  changes jsonb not null,
  -- The columns that the file has now, so the same change is not written down twice.
  now jsonb not null,
  happened_at timestamptz not null default now()
);
create index on column_changes (dataset_id, id desc);

-- Who did what. It stays when the dataset is deleted, so also that can be seen.
create table events (
  id bigint generated always as identity primary key,
  user_id uuid not null references users on delete cascade,
  dataset_id uuid,
  dataset_name varchar(80) not null,
  kind varchar(20) not null,
  detail varchar(300) not null default '',
  happened_at timestamptz not null default now()
);
create index on events (user_id, id desc);
create index on events (dataset_id, id desc);

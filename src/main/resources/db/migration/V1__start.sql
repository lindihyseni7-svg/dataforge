create table users (
  id uuid primary key,
  name varchar(80) not null,
  email varchar(254) not null unique,
  password_hash varchar(200) not null,
  is_demo boolean not null default false,
  created_at timestamptz not null default now()
);

create table datasets (
  id uuid primary key,
  user_id uuid not null references users on delete cascade,
  name varchar(80) not null,
  source_url varchar(2000),
  every_hours int,
  next_run_at timestamptz,
  -- The columns, the cleaning steps and the rules as the person wrote them.
  recipe jsonb not null,
  -- What the last good run made: its table and the columns in it.
  table_name varchar(63),
  loaded_columns jsonb,
  loaded_rows int not null default 0,
  loaded_at timestamptz,
  -- The chart that is shown first, and the code of the public page, if there is one.
  chart jsonb,
  share_code varchar(32) unique,
  created_at timestamptz not null default now()
);
create index on datasets (user_id);
create index on datasets (next_run_at) where next_run_at is not null;

-- The file as it came, so every run can start again from the original.
create table raw_files (
  dataset_id uuid primary key references datasets on delete cascade,
  content bytea not null,
  fetched_at timestamptz not null default now()
);

create table runs (
  id uuid primary key,
  dataset_id uuid not null references datasets on delete cascade,
  status varchar(10) not null default 'QUEUED' check (status in ('QUEUED', 'RUNNING', 'DONE', 'FAILED')),
  started_by varchar(10) not null,
  rows_read int not null default 0,
  rows_loaded int not null default 0,
  rows_removed int not null default 0,
  rows_rejected int not null default 0,
  report jsonb,
  problem varchar(300),
  created_at timestamptz not null default now(),
  started_at timestamptz,
  ended_at timestamptz
);
create index on runs (dataset_id, created_at desc);
-- A dataset has at most one run that waits or works.
create unique index one_active_run on runs (dataset_id) where status in ('QUEUED', 'RUNNING');

create table rejected_rows (
  run_id uuid not null references runs on delete cascade,
  line int not null,
  reason varchar(300) not null,
  data jsonb not null,
  primary key (run_id, line)
);

-- The cleaned data. Every good run makes a new table here, and the old one is dropped.
create schema warehouse;

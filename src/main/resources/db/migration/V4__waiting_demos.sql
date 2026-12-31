-- A demo that is filled already and waits for its visitor.
alter table users add column is_waiting boolean not null default false;
create index on users (created_at) where is_waiting;

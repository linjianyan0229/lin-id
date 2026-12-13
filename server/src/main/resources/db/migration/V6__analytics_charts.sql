-- V6: OIDC access events and analytics query indexes.
create table app_access_event (
  id bigserial primary key,
  user_id varchar(36) not null references id_user(id) on delete cascade,
  client_id varchar(100) not null,
  event_type varchar(20) not null check (event_type in ('TOKEN_ISSUED', 'USERINFO')),
  created_at timestamptz not null default now()
);

create index idx_app_access_user_time on app_access_event(user_id, created_at desc);
create index idx_app_access_user_client_time on app_access_event(user_id, client_id, created_at desc);
create index idx_app_access_time on app_access_event(created_at desc);
create index idx_user_created_at on id_user(created_at desc);
create index idx_audit_action_time on audit_event(action, result, created_at desc);

insert into app_access_event(user_id, client_id, event_type, created_at)
select a.principal_name, c.client_id, 'TOKEN_ISSUED', a.access_token_issued_at
from oauth2_authorization a
join oauth2_registered_client c on c.id = a.registered_client_id
where a.access_token_issued_at is not null
  and exists (select 1 from id_user u where u.id = a.principal_name);

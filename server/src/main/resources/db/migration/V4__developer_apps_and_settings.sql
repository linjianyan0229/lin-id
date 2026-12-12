alter table oauth2_registered_client alter column redirect_uris type varchar(2000);
create table client_metadata (
  client_id varchar(100) primary key references client_status(client_id) on delete cascade,
  owner_user_id varchar(36) references id_user(id) on delete set null,
  homepage_url varchar(512),
  backend_callback_url varchar(512),
  frontend_callback_url varchar(512),
  icon_bytes bytea,
  icon_content_type varchar(40),
  icon_updated_at timestamptz,
  disabled_by_admin boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index idx_client_metadata_owner on client_metadata(owner_user_id, created_at desc);
create table system_setting (
  setting_key varchar(100) primary key,
  setting_value text not null,
  encrypted boolean not null default false,
  updated_by varchar(36),
  updated_at timestamptz not null default now()
);

-- V5: 用户自定义头像、服务状态历史采样、双语系统公告
create table user_avatar (
  user_id varchar(36) primary key references id_user(id) on delete cascade,
  avatar_bytes bytea not null,
  content_type varchar(40) not null,
  updated_at timestamptz not null default now()
);

create table service_status_sample (
  id bigserial primary key,
  sampled_at timestamptz not null default now(),
  overall_status varchar(20) not null check (overall_status in ('OPERATIONAL', 'DEGRADED', 'OUTAGE')),
  db_status varchar(20) not null,
  db_latency_ms int not null,
  auth_status varchar(20) not null,
  oidc_status varchar(20) not null,
  mail_status varchar(20) not null,
  turnstile_status varchar(20) not null
);

create index idx_status_sample_time
  on service_status_sample(sampled_at desc);

create table announcement (
  id varchar(36) primary key,
  title_zh varchar(160) not null,
  title_en varchar(160) not null,
  content_zh text not null,
  content_en text not null,
  level varchar(20) not null default 'INFO'
    check (level in ('INFO', 'WARNING', 'MAINTENANCE', 'CRITICAL')),
  placement varchar(20) not null default 'ALL'
    check (placement in ('ALL', 'AUTH', 'WORKSPACE', 'STATUS')),
  pinned boolean not null default false,
  dismissible boolean not null default true,
  active boolean not null default true,
  starts_at timestamptz,
  ends_at timestamptz,
  created_by varchar(36) references id_user(id) on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create index idx_announcement_active_window
  on announcement(active, pinned desc, updated_at desc);

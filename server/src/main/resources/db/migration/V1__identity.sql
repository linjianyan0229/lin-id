create table id_user (
 id varchar(36) primary key, nickname varchar(80) not null,
 status varchar(20) not null default 'ACTIVE' check (status in ('ACTIVE','DISABLED')),
 role varchar(20) not null default 'USER' check (role in ('USER','ADMIN')),
 locale varchar(10) not null default 'zh-CN', created_at timestamptz not null default now()
);
create table identity_email (
 user_id varchar(36) primary key references id_user(id), normalized varchar(254) not null unique,
 verified boolean not null default false
);
create table password_credential (
 user_id varchar(36) primary key references id_user(id), password_hash varchar(200) not null,
 changed_at timestamptz not null default now()
);
create table verification_token (
 token_hash varchar(64) primary key, user_id varchar(36) not null references id_user(id),
 purpose varchar(20) not null, expires_at timestamptz not null, created_at timestamptz not null default now()
);
create index verification_user on verification_token(user_id,purpose);
create table audit_event (
 id bigserial primary key, actor varchar(254), target varchar(254), action varchar(80) not null,
 result varchar(20) not null, created_at timestamptz not null default now()
);
create index audit_actor on audit_event(actor,created_at desc);
create table client_status (
 client_id varchar(100) primary key, enabled boolean not null default true, created_at timestamptz not null default now()
);
create table rate_limit (bucket varchar(300) primary key, hits int not null, expires_at timestamptz not null);

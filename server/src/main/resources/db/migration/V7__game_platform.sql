-- V7: 游戏平台生态（游戏接入、媒体资源、玩家账号绑定、一次性启动票据与游玩日志）
create table game (
  id varchar(36) primary key,
  slug varchar(64) not null unique,
  name_zh varchar(120) not null,
  name_en varchar(120) not null,
  summary_zh varchar(400) not null default '',
  summary_en varchar(400) not null default '',
  category varchar(32) not null default 'OTHER'
    check (category in ('RPG', 'SLG', 'ACTION', 'CASUAL', 'CARD', 'SANDBOX', 'OTHER')),
  status varchar(20) not null default 'DRAFT'
    check (status in ('DRAFT', 'PENDING_VERIFY', 'ACTIVE', 'MAINTENANCE', 'DISABLED')),
  featured boolean not null default false,
  sort_order int not null default 100,
  launch_url varchar(512) not null,
  auth_endpoint_url varchar(512),
  auth_mode varchar(20) not null default 'HMAC_SHA256'
    check (auth_mode in ('HMAC_SHA256', 'BEARER_KEY')),
  provider_key_enc text not null,
  platform_game_id varchar(64) not null unique,
  platform_secret_hash varchar(200) not null,
  oidc_client_id varchar(100),
  share_email boolean not null default false,
  require_verified_email boolean not null default true,
  ticket_param varchar(32) not null default 'ly_ticket',
  confirm_exit boolean not null default true,
  allow_modals boolean not null default false,
  frame_status varchar(20) not null default 'UNKNOWN'
    check (frame_status in ('UNKNOWN', 'ALLOWED', 'BLOCKED')),
  handshake_status varchar(20) not null default 'UNVERIFIED'
    check (handshake_status in ('UNVERIFIED', 'READY', 'FAILED')),
  last_check_error varchar(80),
  verified_at timestamptz,
  provider_verified_at timestamptz,
  created_by varchar(36) references id_user(id) on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create index idx_game_catalog
  on game(status, featured desc, sort_order asc, updated_at desc);

-- 二进制媒体独立建表，避免列表查询扫描 bytea
create table game_media (
  game_id varchar(36) not null references game(id) on delete cascade,
  kind varchar(16) not null check (kind in ('ICON', 'COVER')),
  media_bytes bytea not null,
  content_type varchar(40) not null,
  updated_at timestamptz not null default now(),
  primary key (game_id, kind)
);

-- 玩家在每款游戏内的隔离身份映射（防跨游戏画像关联）
create table player_game_account (
  user_id varchar(36) not null references id_user(id) on delete cascade,
  game_id varchar(36) not null references game(id) on delete cascade,
  player_open_id varchar(64) not null unique,
  provider_player_id varchar(128),
  status varchar(20) not null default 'PENDING'
    check (status in ('PENDING', 'BOUND', 'FAILED')),
  launch_count int not null default 0,
  total_play_seconds bigint not null default 0,
  provisioned_at timestamptz,
  last_launched_at timestamptz,
  created_at timestamptz not null default now(),
  primary key (user_id, game_id)
);

create index idx_player_game_recent
  on player_game_account(user_id, last_launched_at desc);

-- 60 秒一次性启动票据（仅存 SHA-256 哈希，原子 UPDATE 核销防重放）
create table game_launch_ticket (
  ticket_hash varchar(64) primary key,
  launch_id varchar(36) not null,
  game_id varchar(36) not null references game(id) on delete cascade,
  user_id varchar(36) not null references id_user(id) on delete cascade,
  player_open_id varchar(64) not null,
  is_new_player boolean not null,
  expires_at timestamptz not null,
  used_at timestamptz,
  created_at timestamptz not null default now()
);

create index idx_game_ticket_expires
  on game_launch_ticket(expires_at);

create table game_launch_log (
  launch_id varchar(36) primary key,
  game_id varchar(36) not null references game(id) on delete cascade,
  user_id varchar(36) not null references id_user(id) on delete cascade,
  started_at timestamptz not null default now(),
  ended_at timestamptz,
  duration_seconds int not null default 0,
  exit_reason varchar(24)
    check (exit_reason is null or exit_reason in ('USER_EXIT', 'IFRAME_ERROR', 'WINDOW_CLOSED', 'ADMIN_DISABLED'))
);

create index idx_game_launch_user_time
  on game_launch_log(user_id, started_at desc);

create index idx_game_launch_game_time
  on game_launch_log(game_id, started_at desc);

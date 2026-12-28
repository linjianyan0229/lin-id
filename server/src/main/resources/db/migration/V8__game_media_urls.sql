-- Each media slot holds either an uploaded image or its public URL.
alter table game_media
  add column external_url varchar(2048),
  alter column media_bytes drop not null,
  alter column content_type drop not null,
  add constraint game_media_one_source check (
    (external_url is null and media_bytes is not null and content_type is not null)
    or (external_url is not null and external_url <> '' and media_bytes is null and content_type is null)
  );

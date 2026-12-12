-- PostgreSQL text columns expected by JdbcOAuth2AuthorizationService 1.5.8.
alter table oauth2_authorization alter column attributes type text using convert_from(attributes, 'UTF8');
alter table oauth2_authorization alter column authorization_code_value type text using convert_from(authorization_code_value, 'UTF8');
alter table oauth2_authorization alter column authorization_code_metadata type text using convert_from(authorization_code_metadata, 'UTF8');
alter table oauth2_authorization alter column access_token_value type text using convert_from(access_token_value, 'UTF8');
alter table oauth2_authorization alter column access_token_metadata type text using convert_from(access_token_metadata, 'UTF8');
alter table oauth2_authorization alter column oidc_id_token_value type text using convert_from(oidc_id_token_value, 'UTF8');
alter table oauth2_authorization alter column oidc_id_token_metadata type text using convert_from(oidc_id_token_metadata, 'UTF8');
alter table oauth2_authorization alter column refresh_token_value type text using convert_from(refresh_token_value, 'UTF8');
alter table oauth2_authorization alter column refresh_token_metadata type text using convert_from(refresh_token_metadata, 'UTF8');
alter table oauth2_authorization alter column user_code_value type text using convert_from(user_code_value, 'UTF8');
alter table oauth2_authorization alter column user_code_metadata type text using convert_from(user_code_metadata, 'UTF8');
alter table oauth2_authorization alter column device_code_value type text using convert_from(device_code_value, 'UTF8');
alter table oauth2_authorization alter column device_code_metadata type text using convert_from(device_code_metadata, 'UTF8');
alter table oauth2_authorization_consent add column granted_at timestamptz not null default now();
create unique index oauth2_client_identifier on oauth2_registered_client(client_id);

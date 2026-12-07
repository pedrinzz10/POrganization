-- Login próprio da API (etapa 9): usuários, refresh tokens e tokens de e-mail.
create table app_users (
    id                 uuid primary key,
    email              text        not null,
    password_hash      text        not null,
    email_confirmed_at timestamptz,
    created_at         timestamptz not null default now(),
    updated_at         timestamptz not null default now()
);

-- E-mail único sem diferenciar maiúsculas
create unique index app_users_email_lower_uk on app_users (lower(email));

create table refresh_tokens (
    id          uuid primary key,
    user_id     uuid        not null references app_users (id) on delete cascade,
    family_id   uuid        not null,
    token_hash  text        not null unique,
    expires_at  timestamptz not null,
    revoked_at  timestamptz,
    replaced_by uuid,
    created_at  timestamptz not null default now()
);

create index refresh_tokens_user_idx on refresh_tokens (user_id);
create index refresh_tokens_family_idx on refresh_tokens (family_id);

create table email_tokens (
    id         uuid primary key,
    user_id    uuid        not null references app_users (id) on delete cascade,
    purpose    text        not null check (purpose in ('CONFIRM_EMAIL', 'RESET_PASSWORD')),
    token_hash text        not null unique,
    expires_at timestamptz not null,
    used_at    timestamptz,
    created_at timestamptz not null default now()
);

create index email_tokens_user_idx on email_tokens (user_id);

-- RLS sem policies, como nas demais tabelas
alter table app_users enable row level security;
alter table refresh_tokens enable row level security;
alter table email_tokens enable row level security;

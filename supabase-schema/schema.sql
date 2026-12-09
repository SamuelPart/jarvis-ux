-- ============================================================================
-- JARVIS — Spatial Cross-Device Ecosystem (Android <-> Windows)
-- Supabase PostgreSQL Schema + Row Level Security (RLS) + Realtime Publication
-- ============================================================================

-- Enable UUID generation
create extension if not exists "pgcrypto";

-- ----------------------------------------------------------------------------
-- 1. ENUMERATIONS & CONSTRAINTS
-- ----------------------------------------------------------------------------
do $$
begin
    if not exists (select 1 from pg_type where typname = 'jarvis_device_platform') then
        create type public.jarvis_device_platform as enum ('ANDROID', 'WINDOWS');
    end if;

    if not exists (select 1 from pg_type where typname = 'jarvis_command_status') then
        create type public.jarvis_command_status as enum (
            'PENDING',
            'DELIVERED',
            'EXECUTING',
            'COMPLETED',
            'FAILED'
        );
    end if;
end
$$;

-- ----------------------------------------------------------------------------
-- 2. TABLE: user_devices
-- Stores paired Android & Windows endpoints with live heartbeat telemetry.
-- ----------------------------------------------------------------------------
create table if not exists public.user_devices (
    id              uuid primary key default gen_random_uuid(),
    user_id         uuid not null references auth.users (id) on delete cascade,
    device_key      text not null,
    device_name     text not null,
    platform        public.jarvis_device_platform not null,
    is_online       boolean not null default true,
    app_version     text not null default '1.0.0',
    telemetry_json  jsonb not null default '{}'::jsonb,
    last_seen_at    timestamptz not null default timezone('utc', now()),
    created_at      timestamptz not null default timezone('utc', now()),
    updated_at      timestamptz not null default timezone('utc', now()),
    constraint uq_user_device_key unique (user_id, device_key)
);

create index if not exists idx_user_devices_user_platform
    on public.user_devices (user_id, platform);

-- ----------------------------------------------------------------------------
-- 3. TABLE: device_commands
-- Real-time bridge table connecting Android <-> Windows as one unified system.
-- Required columns per specification:
-- (id, user_id, source_device, target_device, command_type, payload_json, status, response_text, created_at)
-- ----------------------------------------------------------------------------
create table if not exists public.device_commands (
    id              uuid primary key default gen_random_uuid(),
    user_id         uuid not null references auth.users (id) on delete cascade,
    source_device   text not null check (source_device in ('ANDROID', 'WINDOWS')),
    target_device   text not null check (target_device in ('ANDROID', 'WINDOWS')),
    command_type    text not null check (
        command_type in (
            'OPEN_URL',
            'OPEN_APP',
            'TYPE_TEXT',
            'MEDIA_CONTROL',
            'SET_VOLUME',
            'SYSTEM_POWER',
            'GET_TELEMETRY',
            'SET_ALARM',
            'MAKE_CALL',
            'OPEN_MAPS',
            'SEND_MESSAGE',
            'SPEAK_TEXT'
        )
    ),
    payload_json    jsonb not null default '{}'::jsonb,
    status          text not null default 'PENDING' check (
        status in ('PENDING', 'DELIVERED', 'EXECUTING', 'COMPLETED', 'FAILED')
    ),
    response_text   text,
    provider_used   text,
    latency_ms      integer,
    created_at      timestamptz not null default timezone('utc', now()),
    executed_at     timestamptz
);

create index if not exists idx_device_commands_user_target_status
    on public.device_commands (user_id, target_device, status, created_at desc);

create index if not exists idx_device_commands_created_at
    on public.device_commands (created_at desc);

-- Ensure full row data is broadcast over Supabase Realtime on UPDATE events
alter table public.user_devices replica identity full;
alter table public.device_commands replica identity full;

-- ----------------------------------------------------------------------------
-- 4. TABLE: device_pairing_tokens
-- Allows instant QR-code linking from Windows Desktop to Android App.
-- ----------------------------------------------------------------------------
create table if not exists public.device_pairing_tokens (
    id              uuid primary key default gen_random_uuid(),
    user_id         uuid not null references auth.users (id) on delete cascade,
    pairing_code    text not null unique,
    issuer_device   text not null check (issuer_device in ('ANDROID', 'WINDOWS')),
    claimed         boolean not null default false,
    expires_at      timestamptz not null default (timezone('utc', now()) + interval '10 minutes'),
    created_at      timestamptz not null default timezone('utc', now())
);

create index if not exists idx_pairing_tokens_code
    on public.device_pairing_tokens (pairing_code)
    where claimed = false;

-- ----------------------------------------------------------------------------
-- 5. AUTOMATIC TIMESTAMP TRIGGERS
-- ----------------------------------------------------------------------------
create or replace function public.handle_jarvis_updated_at()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    new.updated_at = timezone('utc', now());
    return new;
end;
$$;

drop trigger if exists trg_user_devices_updated_at on public.user_devices;
create trigger trg_user_devices_updated_at
    before update on public.user_devices
    for each row
    execute function public.handle_jarvis_updated_at();

create or replace function public.handle_command_completion_timestamp()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    if new.status in ('COMPLETED', 'FAILED') and old.status is distinct from new.status then
        new.executed_at = timezone('utc', now());
    end if;
    return new;
end;
$$;

drop trigger if exists trg_device_commands_executed_at on public.device_commands;
create trigger trg_device_commands_executed_at
    before update on public.device_commands
    for each row
    execute function public.handle_command_completion_timestamp();

-- ----------------------------------------------------------------------------
-- 6. STRICT ROW LEVEL SECURITY (RLS)
-- Guarantees strict multi-tenant isolation: users only ever read/write their own rows.
-- ----------------------------------------------------------------------------
alter table public.user_devices enable row level security;
alter table public.device_commands enable row level security;
alter table public.device_pairing_tokens enable row level security;

-- Policies for user_devices
drop policy if exists "Users view own devices" on public.user_devices;
create policy "Users view own devices"
    on public.user_devices
    for select
    to authenticated
    using (auth.uid() = user_id);

drop policy if exists "Users register own devices" on public.user_devices;
create policy "Users register own devices"
    on public.user_devices
    for insert
    to authenticated
    with check (auth.uid() = user_id);

drop policy if exists "Users update own devices" on public.user_devices;
create policy "Users update own devices"
    on public.user_devices
    for update
    to authenticated
    using (auth.uid() = user_id)
    with check (auth.uid() = user_id);

drop policy if exists "Users delete own devices" on public.user_devices;
create policy "Users delete own devices"
    on public.user_devices
    for delete
    to authenticated
    using (auth.uid() = user_id);

-- Policies for device_commands
drop policy if exists "Users view own commands" on public.device_commands;
create policy "Users view own commands"
    on public.device_commands
    for select
    to authenticated
    using (auth.uid() = user_id);

drop policy if exists "Users dispatch own commands" on public.device_commands;
create policy "Users dispatch own commands"
    on public.device_commands
    for insert
    to authenticated
    with check (auth.uid() = user_id);

drop policy if exists "Users update own commands" on public.device_commands;
create policy "Users update own commands"
    on public.device_commands
    for update
    to authenticated
    using (auth.uid() = user_id)
    with check (auth.uid() = user_id);

drop policy if exists "Users delete own commands" on public.device_commands;
create policy "Users delete own commands"
    on public.device_commands
    for delete
    to authenticated
    using (auth.uid() = user_id);

-- Policies for device_pairing_tokens
drop policy if exists "Users manage own pairing tokens" on public.device_pairing_tokens;
create policy "Users manage own pairing tokens"
    on public.device_pairing_tokens
    for all
    to authenticated
    using (auth.uid() = user_id)
    with check (auth.uid() = user_id);

-- ----------------------------------------------------------------------------
-- 7. SUPABASE REALTIME PUBLICATION
-- Enables low-latency WebSocket push to Windows Tauri & Android Kotlin clients.
-- ----------------------------------------------------------------------------
do $$
begin
    if not exists (
        select 1
        from pg_publication_tables
        where pubname = 'supabase_realtime'
          and schemaname = 'public'
          and tablename = 'user_devices'
    ) then
        alter publication supabase_realtime add table public.user_devices;
    end if;

    if not exists (
        select 1
        from pg_publication_tables
        where pubname = 'supabase_realtime'
          and schemaname = 'public'
          and tablename = 'device_commands'
    ) then
        alter publication supabase_realtime add table public.device_commands;
    end if;
end
$$;

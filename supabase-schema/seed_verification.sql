-- ============================================================================
-- JARVIS — Verification & Maintenance Helpers for Supabase
-- Run in Supabase SQL Editor after schema.sql to inspect RLS & Realtime status.
-- ============================================================================

-- 1. Verify RLS is enabled on all JARVIS tables
select
    schemaname,
    tablename,
    rowsecurity as rls_enabled
from pg_tables
where schemaname = 'public'
  and tablename in ('user_devices', 'device_commands', 'device_pairing_tokens');

-- 2. Verify tables are attached to supabase_realtime publication
select
    pubname,
    schemaname,
    tablename
from pg_publication_tables
where pubname = 'supabase_realtime'
  and schemaname = 'public';

-- 3. Optional housekeeping helper: prune completed commands older than 7 days
create or replace function public.prune_old_jarvis_commands()
returns integer
language plpgsql
security definer
set search_path = public
as $$
declare
    deleted_count integer;
begin
    delete from public.device_commands
    where status in ('COMPLETED', 'FAILED')
      and created_at < timezone('utc', now()) - interval '7 days';

    get diagnostics deleted_count = row_count;
    return deleted_count;
end;
$$;

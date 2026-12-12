-- Vela 4.87: approve a new phone by email, for people with no other phone (and no authenticator app).
-- Run once in Supabase: SQL Editor > New query > paste all of this > Run. Safe to run again.
-- Needs device-approval.sql and mfa-recovery.sql (for vela_signed_in_with) first.
--
-- Two proofs, like the other phone would give:
--   1. vela_device_email_start: from a sign-in made with the password (or Google) in the last 15 minutes, on this phone;
--   2. vela_approve_with_email: from the sign-in made with the link Vela emailed, within 30 minutes of step 1,
--      on the same phone (the phone's own secret key must match).
-- Someone with only the password, or only the email, cannot do it.

create table if not exists public.vela_device_email (
    user_id uuid not null references auth.users (id) on delete cascade,
    device_id text not null,
    started_at timestamptz not null default now(),
    primary key (user_id, device_id)
);
alter table public.vela_device_email enable row level security;  -- no policies: only the functions below touch it

create or replace function public.vela_device_email_start(p_device text, p_secret text) returns boolean
language plpgsql security definer set search_path = public, extensions
as $$
declare uid uuid := auth.uid();
begin
    if uid is null then raise exception 'not signed in'; end if;
    if not public.vela_signed_in_with(array['password', 'oauth'], 15) then
        raise exception 'sign in with your password again first';
    end if;
    if not exists (select 1 from public.vela_devices
                   where user_id = uid and device_id = p_device and secret_hash = public.vela_hash(p_secret)) then
        raise exception 'unknown device';
    end if;
    insert into public.vela_device_email (user_id, device_id, started_at) values (uid, p_device, now())
        on conflict (user_id, device_id) do update set started_at = excluded.started_at;
    return true;
end $$;

create or replace function public.vela_approve_with_email(p_device text, p_secret text) returns text
language plpgsql security definer set search_path = public, extensions
as $$
declare uid uuid := auth.uid();
begin
    if uid is null then raise exception 'not signed in'; end if;
    if not public.vela_signed_in_with(array['otp', 'magiclink'], 15) then
        raise exception 'use the link from the email first';
    end if;
    if not exists (select 1 from public.vela_device_email
                   where user_id = uid and device_id = p_device and started_at > now() - interval '30 minutes') then
        raise exception 'not started or too old: start again';
    end if;
    update public.vela_devices set approved = true, last_seen = now()
        where user_id = uid and device_id = p_device and secret_hash = public.vela_hash(p_secret);
    if not found then raise exception 'unknown device'; end if;
    update public.vela_login_requests set status = 'approved', decided_at = now()
        where user_id = uid and device_id = p_device and status = 'pending';
    delete from public.vela_device_email where user_id = uid and device_id = p_device;
    return 'approved';
end $$;

revoke all on function public.vela_device_email_start(text, text) from public, anon;
revoke all on function public.vela_approve_with_email(text, text) from public, anon;
grant execute on function public.vela_device_email_start(text, text) to authenticated;
grant execute on function public.vela_approve_with_email(text, text) to authenticated;

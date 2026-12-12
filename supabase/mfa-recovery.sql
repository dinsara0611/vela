-- Vela: recovery codes for two-step verification.
-- Run this once in Supabase: Dashboard > SQL Editor > New query > paste all of this > Run.
-- Safe to run again.
--
-- How it works
-- * When two-step is turned on (or from Settings), the app makes 8 one-time recovery codes and shows them once.
--   Only a SHA-256 hash of each code is stored here, never the code itself.
-- * Saving new codes needs a sign-in that passed the authenticator code (aal2), so nobody with only the
--   password can replace them.
-- * Someone stuck at "Enter your code" can type one recovery code. If it matches an unused one, the account's
--   authenticator keys are removed (two-step turns off) and all recovery codes are cleared; they sign in and can
--   turn two-step on again. Five wrong tries per hour per account at most.
-- * Tables can only be changed by the functions below; nobody can read the hashes from the app.

create extension if not exists pgcrypto with schema extensions;

create table if not exists public.vela_mfa_recovery (
    user_id uuid not null references auth.users (id) on delete cascade,
    code_hash text not null,
    created_at timestamptz not null default now(),
    primary key (user_id, code_hash)
);
create table if not exists public.vela_mfa_recovery_tries (
    user_id uuid not null references auth.users (id) on delete cascade,
    tried_at timestamptz not null default now()
);
create index if not exists vela_mfa_recovery_tries_user on public.vela_mfa_recovery_tries (user_id, tried_at);

alter table public.vela_mfa_recovery enable row level security;
alter table public.vela_mfa_recovery_tries enable row level security;
-- No policies on purpose: the app can't read or change these tables directly.

create or replace function public.vela_recovery_hash(p_code text) returns text
language sql immutable set search_path = public, extensions
as $$ select encode(extensions.digest(upper(regexp_replace(coalesce(p_code, ''), '[^A-Za-z0-9]', '', 'g')), 'sha256'), 'hex') $$;

-- Replace this account's recovery codes. Needs a sign-in with the authenticator code.
create or replace function public.vela_set_recovery_codes(p_codes text[]) returns int
language plpgsql security definer set search_path = public, extensions
as $$
declare
    uid uuid := auth.uid();
    c text;
    n int := 0;
begin
    if uid is null then raise exception 'not signed in'; end if;
    if coalesce(auth.jwt() ->> 'aal', '') <> 'aal2' then raise exception 'authenticator code needed'; end if;
    if p_codes is null or array_length(p_codes, 1) is null or array_length(p_codes, 1) > 20 then raise exception 'bad codes'; end if;
    delete from public.vela_mfa_recovery where user_id = uid;
    foreach c in array p_codes loop
        if length(regexp_replace(c, '[^A-Za-z0-9]', '', 'g')) < 10 then raise exception 'code too short'; end if;
        insert into public.vela_mfa_recovery (user_id, code_hash) values (uid, public.vela_recovery_hash(c)) on conflict do nothing;
        n := n + 1;
    end loop;
    return n;
end $$;

-- How many unused recovery codes this account has (for Settings).
create or replace function public.vela_recovery_count() returns int
language sql security definer set search_path = public
as $$ select count(*)::int from public.vela_mfa_recovery where user_id = auth.uid() $$;

-- Use one recovery code while stuck at "Enter your code" (a password sign-in, aal1, is enough).
create or replace function public.vela_use_recovery_code(p_code text) returns text
language plpgsql security definer set search_path = public, extensions
as $$
declare
    uid uuid := auth.uid();
    tries int;
begin
    if uid is null then raise exception 'not signed in'; end if;
    select count(*) into tries from public.vela_mfa_recovery_tries where user_id = uid and tried_at > now() - interval '1 hour';
    if tries >= 5 then raise exception 'too many tries'; end if;
    insert into public.vela_mfa_recovery_tries (user_id) values (uid);
    delete from public.vela_mfa_recovery where user_id = uid and code_hash = public.vela_recovery_hash(p_code);
    if not found then raise exception 'wrong recovery code'; end if;
    -- The code is right: turn two-step off for this account so they can sign in and set it up again.
    delete from auth.mfa_factors where user_id = uid;
    delete from public.vela_mfa_recovery where user_id = uid;
    delete from public.vela_mfa_recovery_tries where user_id = uid;
    return 'ok';
end $$;

revoke all on function public.vela_set_recovery_codes(text[]) from public, anon;
revoke all on function public.vela_recovery_count() from public, anon;
revoke all on function public.vela_use_recovery_code(text) from public, anon;
revoke all on function public.vela_recovery_hash(text) from public, anon, authenticated;
grant execute on function public.vela_set_recovery_codes(text[]) to authenticated;
grant execute on function public.vela_recovery_count() to authenticated;
grant execute on function public.vela_use_recovery_code(text) to authenticated;

-- ---------------------------------------------------------------------------------------------------------------
-- "Set up two-step again" with email (Vela 4.84). For someone whose authenticator code stopped working and who has
-- no recovery code. Two proofs are needed, just like two-step itself:
--   1. vela_mfa_reset_start: called from a sign-in made with the password (or Google) in the last 15 minutes;
--   2. vela_mfa_reset_finish: called from a sign-in made with the code or link Supabase emailed, within 30 minutes
--      of step 1 and 15 minutes of that email sign-in.
-- Only then are the account's two-step entries removed, so the person can sign in and set two-step up again.
-- Someone with only the password, or only the email, cannot do it.
-- ---------------------------------------------------------------------------------------------------------------
create table if not exists public.vela_mfa_reset (
    user_id uuid primary key references auth.users (id) on delete cascade,
    started_at timestamptz not null default now()
);
alter table public.vela_mfa_reset enable row level security;  -- no policies: only the functions below touch it

-- true when this sign-in used one of the given methods in the last p_minutes minutes (read from the JWT "amr" list)
create or replace function public.vela_signed_in_with(p_methods text[], p_minutes int)
returns boolean language sql stable set search_path = '' as $$
    select exists (
        select 1 from jsonb_array_elements(coalesce(auth.jwt() -> 'amr', '[]'::jsonb)) a
        where a ->> 'method' = any (p_methods)
          and to_timestamp((a ->> 'timestamp')::double precision) > now() - make_interval(mins => p_minutes)
    );
$$;

create or replace function public.vela_mfa_reset_start()
returns boolean language plpgsql security definer set search_path = '' as $$
declare uid uuid := auth.uid();
begin
    if uid is null then raise exception 'not signed in'; end if;
    if not public.vela_signed_in_with(array['password', 'oauth'], 15) then
        raise exception 'sign in with your password again first';
    end if;
    insert into public.vela_mfa_reset (user_id, started_at) values (uid, now())
        on conflict (user_id) do update set started_at = excluded.started_at;
    return true;
end; $$;

create or replace function public.vela_mfa_reset_finish()
returns boolean language plpgsql security definer set search_path = '' as $$
declare uid uuid := auth.uid();
begin
    if uid is null then raise exception 'not signed in'; end if;
    if not public.vela_signed_in_with(array['otp', 'magiclink', 'email/signup'], 15) then
        raise exception 'use the code or link from the email first';
    end if;
    if not exists (select 1 from public.vela_mfa_reset r where r.user_id = uid and r.started_at > now() - interval '30 minutes') then
        raise exception 'reset not started or too old: start again';
    end if;
    delete from auth.mfa_factors where user_id = uid;
    delete from public.vela_mfa_reset where user_id = uid;
    delete from public.vela_mfa_recovery where user_id = uid;
    return true;
end; $$;

revoke all on function public.vela_signed_in_with(text[], int) from public, anon;
revoke all on function public.vela_mfa_reset_start() from public, anon;
revoke all on function public.vela_mfa_reset_finish() from public, anon;
grant execute on function public.vela_signed_in_with(text[], int) to authenticated;
grant execute on function public.vela_mfa_reset_start() to authenticated;
grant execute on function public.vela_mfa_reset_finish() to authenticated;

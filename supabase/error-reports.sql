-- Vela error reports: short technical notes the app sends when something breaks (no personal or money data).
-- Run once in Supabase > SQL Editor > New query > Run. Safe to run again.
-- The app can only ADD a report; nobody can read them except you in the Supabase dashboard (Table Editor > vela_errors).

create table if not exists public.vela_errors (
    id bigint generated always as identity primary key,
    created_at timestamptz not null default now(),
    app_version text not null default '' check (char_length(app_version) <= 20),
    platform text not null default '' check (char_length(platform) <= 10),
    device text not null default '' check (char_length(device) <= 60),
    screen text not null default '' check (char_length(screen) <= 20),
    message text not null check (char_length(message) between 1 and 300),
    place text not null default '' check (char_length(place) <= 600)
);
alter table public.vela_errors enable row level security;

drop policy if exists "Anyone can send an error report" on public.vela_errors;
create policy "Anyone can send an error report" on public.vela_errors for insert to anon, authenticated with check (true);
-- No select/update/delete policies: reports can't be read or changed from the app.
revoke select, update, delete on public.vela_errors from anon, authenticated;
grant insert on public.vela_errors to anon, authenticated;

-- Keep 90 days: run this now and then (or ignore, it's tiny).
delete from public.vela_errors where created_at < now() - interval '90 days';

-- Handy view for you: the most common problems this week.
-- select app_version, message, place, count(*) from public.vela_errors
--  where created_at > now() - interval '7 days' group by 1, 2, 3 order by 4 desc;

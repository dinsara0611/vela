-- Vela AI fair use: counts each person's questions per day (Sri Lanka time).
-- Run once in Supabase > SQL Editor > New query > Run. Safe to run again.
-- Only the vela-ai server function (service role) can use it; people can't read or change counts.

create table if not exists public.vela_ai_usage (
    user_id uuid not null references auth.users (id) on delete cascade,
    day date not null,
    questions int not null default 0,
    primary key (user_id, day)
);
alter table public.vela_ai_usage enable row level security;
-- No policies: nobody but the server function can touch it.

-- Adds one question; returns questions left today, or -1 when the limit is already reached.
create or replace function public.vela_ai_bump(p_user uuid, p_limit int)
returns int
language plpgsql
security definer
set search_path = public
as $$
declare
    today date := (now() at time zone 'Asia/Colombo')::date;
    used int;
begin
    insert into public.vela_ai_usage (user_id, day, questions) values (p_user, today, 0)
    on conflict (user_id, day) do nothing;
    update public.vela_ai_usage set questions = questions + 1
     where user_id = p_user and day = today and questions < p_limit
    returning questions into used;
    if used is null then return -1; end if;
    -- Old days are not needed.
    delete from public.vela_ai_usage where user_id = p_user and day < today - 7;
    return p_limit - used;
end;
$$;
revoke all on function public.vela_ai_bump(uuid, int) from public, anon, authenticated;
grant execute on function public.vela_ai_bump(uuid, int) to service_role;

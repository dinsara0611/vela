-- Vela: security hardening (run once in Supabase > SQL Editor > New query > Run).
-- Safe to run more than once. Changes no data, only who may read or write it.

-- 1. Profiles: only you can read your own name and photo link.
--    Before, "Profiles are readable" let anyone with the app's public key list every user's name.
drop policy if exists "Profiles are readable" on public.profiles;
drop policy if exists "Users read own profile" on public.profiles;
create policy "Users read own profile" on public.profiles for select using (auth.uid() = id);

-- 2. Profile photos: a signed-in user may only upload into their own folder (<user id>/...).
--    Before, any signed-in user could add files anywhere in the avatars bucket.
drop policy if exists "Allow authenticated users to upload avatars" on storage.objects;
drop policy if exists "Users upload own avatar" on storage.objects;
create policy "Users upload own avatar" on storage.objects for insert to authenticated
  with check (bucket_id = 'avatars' and (storage.foldername(name))[1] = auth.uid()::text);

drop policy if exists "Users delete own avatar" on storage.objects;
create policy "Users delete own avatar" on storage.objects for delete to authenticated
  using (bucket_id = 'avatars' and (storage.foldername(name))[1] = auth.uid()::text);

-- 3. Make sure row-level security is on for every Vela table (it is in the setup guide; this checks it).
alter table public.profiles enable row level security;
alter table public.vela_records enable row level security;
alter table public.vela_settings enable row level security;
do $$ begin
  if to_regclass('public.vela_devices') is not null then execute 'alter table public.vela_devices enable row level security'; end if;
  if to_regclass('public.vela_login_requests') is not null then execute 'alter table public.vela_login_requests enable row level security'; end if;
  if to_regclass('public.vela_device_settings') is not null then execute 'alter table public.vela_device_settings enable row level security'; end if;
end $$;

-- 4. Check: every table in "public" should show rowsecurity = true.
select tablename, rowsecurity from pg_tables where schemaname = 'public' order by tablename;

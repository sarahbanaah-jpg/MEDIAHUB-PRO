-- MEDIAHUB-PRO Supabase backend foundation.
-- Apply with Supabase CLI or the hosted migration pipeline.
create extension if not exists pgcrypto;

create or replace function public.is_admin()
returns boolean language sql stable
set search_path = ''
as $$ select coalesce((auth.jwt() -> 'app_metadata' ->> 'admin')::boolean, false) $$;

create table public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  display_name text not null default '',
  avatar_url text,
  last_seen timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table public.chats (
  id uuid primary key default gen_random_uuid(),
  member_one uuid not null references auth.users(id) on delete cascade,
  member_two uuid not null references auth.users(id) on delete cascade,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  read_at jsonb not null default '{}'::jsonb,
  disappear_seconds integer not null default 0 check (disappear_seconds in (0,60,3600,86400,604800)),
  check (member_one <> member_two),
  check (member_one < member_two),
  unique(member_one, member_two)
);

create table public.messages (
  id uuid primary key default gen_random_uuid(),
  chat_id uuid not null references public.chats(id) on delete cascade,
  sender_id uuid not null references auth.users(id) on delete cascade,
  receiver_id uuid not null references auth.users(id) on delete cascade,
  type text not null check (type in ('text','image','voice')),
  text text not null default '' check (char_length(text) <= 4000),
  storage_path text,
  created_at timestamptz not null default now(),
  view_limit integer not null default 0 check (view_limit in (0,1,2)),
  view_count integer not null default 0 check (view_count between 0 and 2),
  viewed_by uuid[] not null default '{}',
  deleted_for uuid[] not null default '{}',
  deleted_for_everyone boolean not null default false,
  deleted_at timestamptz,
  expires_at timestamptz,
  check (sender_id <> receiver_id)
);
create index messages_chat_created_idx on public.messages(chat_id, created_at desc);
create index messages_sender_id_idx on public.messages(sender_id);
create index messages_receiver_id_idx on public.messages(receiver_id);

create table public.calls (
  id uuid primary key default gen_random_uuid(),
  chat_id uuid not null references public.chats(id) on delete cascade,
  caller_id uuid not null references auth.users(id) on delete cascade,
  callee_id uuid not null references auth.users(id) on delete cascade,
  status text not null default 'ringing' check(status in ('ringing','answered','ended','declined','missed')),
  created_at timestamptz not null default now(),
  answered_at timestamptz,
  ended_at timestamptz
);
create index calls_chat_id_idx on public.calls(chat_id);
create index calls_caller_id_idx on public.calls(caller_id);
create index calls_callee_id_idx on public.calls(callee_id);

create table public.device_tokens (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  token text not null unique,
  platform text not null default 'android',
  updated_at timestamptz not null default now()
);
create index device_tokens_user_id_idx on public.device_tokens(user_id);

create table public.device_directory (
  installation_id text primary key,
  manufacturer text not null default '',
  model text not null default '',
  android_version text not null default '',
  sdk_int integer not null default 0,
  app_version text not null default '',
  app_version_code integer not null default 0,
  primary_abi text not null default '',
  last_seen timestamptz not null default now()
);

create table public.user_bans (
  user_id uuid primary key references auth.users(id) on delete cascade,
  reason text not null default '',
  created_at timestamptz not null default now(),
  created_by uuid references auth.users(id)
);
create index user_bans_created_by_idx on public.user_bans(created_by);

create table public.announcements (
  id uuid primary key default gen_random_uuid(),
  title text not null check(char_length(title) between 1 and 100),
  message text not null check(char_length(message) between 1 and 2000),
  created_by uuid references auth.users(id),
  created_at timestamptz not null default now()
);
create index announcements_created_by_idx on public.announcements(created_by);

create table public.ai_usage (
  user_id uuid primary key references auth.users(id) on delete cascade,
  request_count integer not null default 0,
  window_started_at timestamptz not null default now()
);

create table public.admin_audit (
  id uuid primary key default gen_random_uuid(),
  actor_id uuid references auth.users(id),
  action text not null,
  target_user_id uuid references auth.users(id),
  details jsonb not null default '{}'::jsonb,
  created_at timestamptz not null default now()
);
create index admin_audit_actor_id_idx on public.admin_audit(actor_id);
create index admin_audit_target_user_id_idx on public.admin_audit(target_user_id);

alter table public.profiles enable row level security;
alter table public.chats enable row level security;
alter table public.messages enable row level security;
alter table public.calls enable row level security;
alter table public.device_tokens enable row level security;
alter table public.device_directory enable row level security;
alter table public.user_bans enable row level security;
alter table public.announcements enable row level security;
alter table public.ai_usage enable row level security;
alter table public.admin_audit enable row level security;

create policy profiles_read_authenticated on public.profiles for select to authenticated using (true);
create policy profiles_insert_self on public.profiles for insert to authenticated with check (id = (select auth.uid()));
create policy profiles_update_self on public.profiles for update to authenticated using (id = (select auth.uid())) with check (id = (select auth.uid()));

create policy chats_member_select on public.chats for select to authenticated using ((select auth.uid()) in (member_one, member_two));
create policy chats_member_insert on public.chats for insert to authenticated with check ((select auth.uid()) in (member_one, member_two));
create policy chats_member_update on public.chats for update to authenticated using ((select auth.uid()) in (member_one, member_two)) with check ((select auth.uid()) in (member_one, member_two));

create policy messages_member_select on public.messages for select to authenticated using (
 exists(select 1 from public.chats c where c.id=chat_id and (select auth.uid()) in (c.member_one,c.member_two))
 and not ((select auth.uid()) = any(deleted_for))
);
create policy messages_member_insert on public.messages for insert to authenticated with check (
 sender_id=(select auth.uid()) and exists(
  select 1 from public.chats c where c.id=chat_id
  and (select auth.uid()) in (c.member_one,c.member_two)
  and receiver_id in (c.member_one,c.member_two)
  and receiver_id <> (select auth.uid())
 )
);
create policy messages_member_update on public.messages for update to authenticated using (
 exists(select 1 from public.chats c where c.id=chat_id and (select auth.uid()) in (c.member_one,c.member_two))
) with check (
 exists(select 1 from public.chats c where c.id=chat_id and (select auth.uid()) in (c.member_one,c.member_two))
);

create policy calls_member_select on public.calls for select to authenticated using (
 exists(select 1 from public.chats c where c.id=chat_id and (select auth.uid()) in (c.member_one,c.member_two))
);
create policy calls_member_insert on public.calls for insert to authenticated with check (
 caller_id=(select auth.uid()) and exists(
  select 1 from public.chats c where c.id=chat_id
  and (select auth.uid()) in (c.member_one,c.member_two)
  and callee_id in (c.member_one,c.member_two)
  and callee_id <> (select auth.uid())
 )
);
create policy calls_member_update on public.calls for update to authenticated using (
 exists(select 1 from public.chats c where c.id=chat_id and (select auth.uid()) in (c.member_one,c.member_two))
) with check (
 exists(select 1 from public.chats c where c.id=chat_id and (select auth.uid()) in (c.member_one,c.member_two))
);

create policy tokens_self_all on public.device_tokens for all to authenticated using (user_id=(select auth.uid())) with check (user_id=(select auth.uid()));
create policy directory_read_authenticated on public.device_directory for select to authenticated using (true);
create policy directory_admin_write on public.device_directory for all to authenticated using (public.is_admin()) with check (public.is_admin());
create policy bans_self_or_admin_read on public.user_bans for select to authenticated using (user_id=(select auth.uid()) or public.is_admin());
create policy bans_admin_write on public.user_bans for all to authenticated using (public.is_admin()) with check (public.is_admin());
create policy announcements_read_authenticated on public.announcements for select to authenticated using (true);
create policy announcements_admin_write on public.announcements for insert to authenticated with check (public.is_admin() and created_by=(select auth.uid()));
create policy ai_usage_self_read on public.ai_usage for select to authenticated using (user_id=(select auth.uid()));
create policy audit_admin_read on public.admin_audit for select to authenticated using (public.is_admin());
create policy audit_admin_insert on public.admin_audit for insert to authenticated with check (public.is_admin() and actor_id=(select auth.uid()));

create or replace function public.handle_new_user()
returns trigger language plpgsql security definer set search_path = ''
as $$
begin
 insert into public.profiles(id,display_name)
 values(new.id,coalesce(new.raw_user_meta_data ->> 'display_name',split_part(coalesce(new.email,''),'@',1)))
 on conflict(id) do nothing;
 return new;
end;
$$;
create trigger on_auth_user_created after insert on auth.users
for each row execute procedure public.handle_new_user();

insert into storage.buckets(id,name,public,file_size_limit,allowed_mime_types)
values('chat-media','chat-media',false,15728640,array['image/*','audio/*'])
on conflict(id) do update set public=false,file_size_limit=15728640,allowed_mime_types=excluded.allowed_mime_types;

create policy chat_media_read_member on storage.objects for select to authenticated using (
 bucket_id='chat-media' and exists(select 1 from public.chats c
 where c.id::text=(storage.foldername(name))[1] and (select auth.uid()) in (c.member_one,c.member_two))
);
create policy chat_media_insert_member on storage.objects for insert to authenticated with check (
 bucket_id='chat-media' and exists(select 1 from public.chats c
 where c.id::text=(storage.foldername(name))[1] and (select auth.uid()) in (c.member_one,c.member_two))
);
create policy chat_media_update_member on storage.objects for update to authenticated using (
 bucket_id='chat-media' and exists(select 1 from public.chats c
 where c.id::text=(storage.foldername(name))[1] and (select auth.uid()) in (c.member_one,c.member_two))
) with check (bucket_id='chat-media');
create policy chat_media_delete_member on storage.objects for delete to authenticated using (
 bucket_id='chat-media' and exists(select 1 from public.chats c
 where c.id::text=(storage.foldername(name))[1] and (select auth.uid()) in (c.member_one,c.member_two))
);

alter publication supabase_realtime add table public.messages;
alter publication supabase_realtime add table public.chats;

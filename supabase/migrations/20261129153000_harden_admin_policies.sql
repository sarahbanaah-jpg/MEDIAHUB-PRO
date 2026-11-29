-- Follow-up hardening for the initial MEDIAHUB-PRO schema.
revoke all on function public.handle_new_user() from public, anon, authenticated;

drop policy if exists directory_admin_write on public.device_directory;
create policy directory_admin_insert on public.device_directory for insert to authenticated with check (public.is_admin());
create policy directory_admin_update on public.device_directory for update to authenticated using (public.is_admin()) with check (public.is_admin());
create policy directory_admin_delete on public.device_directory for delete to authenticated using (public.is_admin());

drop policy if exists bans_admin_write on public.user_bans;
create policy bans_admin_insert on public.user_bans for insert to authenticated with check (public.is_admin());
create policy bans_admin_update on public.user_bans for update to authenticated using (public.is_admin()) with check (public.is_admin());
create policy bans_admin_delete on public.user_bans for delete to authenticated using (public.is_admin());

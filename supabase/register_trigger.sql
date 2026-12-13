-- ============================================================================
-- CampusFind Auto-Create User Profile Trigger on Sign Up
-- Run this script once in Supabase Dashboard -> SQL Editor
-- ============================================================================

-- 1. Trigger function: automatically inserts into public.users when a new auth user signs up
create or replace function public.handle_new_auth_user()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    insert into public.users (id, nim, full_name, email, campus, major)
    values (
        new.id,
        coalesce(new.raw_user_meta_data ->> 'nim', ''),
        coalesce(new.raw_user_meta_data ->> 'full_name', split_part(new.email, '@', 1)),
        new.email,
        coalesce(new.raw_user_meta_data ->> 'campus', 'Kemanggisan'),
        coalesce(new.raw_user_meta_data ->> 'major', '')
    )
    on conflict (id) do nothing;
    return new;
end;
$$;

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created
    after insert on auth.users
    for each row
    execute function public.handle_new_auth_user();

-- 2. Allow authenticated users to insert/upsert their own profile row (fallback when Confirm Email is off)
drop policy if exists "Users can insert own profile" on public.users;
create policy "Users can insert own profile"
    on public.users for insert
    with check (auth.uid() = id);

-- ============================================================================
-- CampusFind Remaining Backend Schema:
--   1. Saved / Bookmarked Items (saved_items)
--   2. Notifications (notifications) + Realtime + Auto-Triggers
--   3. NIM -> Email Lookup RPC for Login via NIM
-- Run this script once in Supabase Dashboard -> SQL Editor
-- ============================================================================

-- 1. Saved / Bookmarked Items
create table if not exists public.saved_items (
    user_id uuid not null references public.users(id) on delete cascade,
    item_id uuid not null references public.items(id) on delete cascade,
    created_at timestamptz not null default now(),
    primary key (user_id, item_id)
);

alter table public.saved_items enable row level security;

drop policy if exists "Users can view their saved items" on public.saved_items;
create policy "Users can view their saved items"
    on public.saved_items for select
    using (auth.uid() = user_id);

drop policy if exists "Users can save items" on public.saved_items;
create policy "Users can save items"
    on public.saved_items for insert
    with check (auth.uid() = user_id);

drop policy if exists "Users can unsave items" on public.saved_items;
create policy "Users can unsave items"
    on public.saved_items for delete
    using (auth.uid() = user_id);

-- 2. Notifications
create table if not exists public.notifications (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references public.users(id) on delete cascade,
    type text not null check (type in ('MATCH', 'MESSAGE', 'STATUS')),
    title text not null,
    body text not null,
    is_unread boolean not null default true,
    related_item_id uuid references public.items(id) on delete cascade,
    related_chat_id uuid references public.chat_rooms(id) on delete cascade,
    created_at timestamptz not null default now()
);

create index if not exists idx_notifications_user_created
    on public.notifications(user_id, created_at desc);

alter table public.notifications enable row level security;

drop policy if exists "Users can view their own notifications" on public.notifications;
create policy "Users can view their own notifications"
    on public.notifications for select
    using (auth.uid() = user_id);

drop policy if exists "Users can update their own notifications" on public.notifications;
create policy "Users can update their own notifications"
    on public.notifications for update
    using (auth.uid() = user_id);

drop policy if exists "Users can delete their own notifications" on public.notifications;
create policy "Users can delete their own notifications"
    on public.notifications for delete
    using (auth.uid() = user_id);

-- Auto-create MESSAGE notification when a chat message is sent
create or replace function public.notify_on_chat_message()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
    v_room record;
    v_recipient uuid;
    v_sender_name text;
begin
    if new.type = 'SYSTEM' or new.sender_id is null then
        return new;
    end if;

    select owner_id, claimer_id, item_id into v_room
    from public.chat_rooms
    where id = new.room_id;

    if v_room is null then
        return new;
    end if;

    v_recipient := case
        when new.sender_id = v_room.owner_id then v_room.claimer_id
        else v_room.owner_id
    end;

    select full_name into v_sender_name
    from public.users
    where id = new.sender_id;

    insert into public.notifications (user_id, type, title, body, related_item_id, related_chat_id)
    values (
        v_recipient,
        'MESSAGE',
        'New message from ' || coalesce(v_sender_name, 'BINUS Student'),
        case
            when new.type = 'IMAGE' then 'Sent a photo: ' || coalesce(nullif(new.content, ''), 'Attachment')
            else new.content
        end,
        v_room.item_id,
        new.room_id
    );

    return new;
end;
$$;

drop trigger if exists on_chat_message_notify on public.chat_messages;
create trigger on_chat_message_notify
    after insert on public.chat_messages
    for each row
    execute function public.notify_on_chat_message();

-- Auto-create STATUS notification when an item is marked RETURNED
create or replace function public.notify_on_item_returned()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    if old.status is distinct from new.status and new.status = 'RETURNED' then
        insert into public.notifications (user_id, type, title, body, related_item_id)
        values (
            new.user_id,
            'STATUS',
            'Item marked as Returned',
            'Your post "' || new.title || '" has been updated to Returned.',
            new.id
        );
    end if;
    return new;
end;
$$;

drop trigger if exists on_item_status_notify on public.items;
create trigger on_item_status_notify
    after update of status on public.items
    for each row
    execute function public.notify_on_item_returned();

-- Enable Realtime on notifications
do $$
begin
    if not exists (
        select 1 from pg_publication_tables
        where pubname = 'supabase_realtime'
          and schemaname = 'public'
          and tablename = 'notifications'
    ) then
        alter publication supabase_realtime add table public.notifications;
    end if;
end;
$$;

-- 3. RPC for Login via NIM (maps NIM -> BINUS email safely)
create or replace function public.get_email_by_nim(p_nim text)
returns text
language sql
security definer
set search_path = public
as $$
    select email from public.users where nim = trim(p_nim) limit 1;
$$;

grant execute on function public.get_email_by_nim(text) to anon, authenticated;

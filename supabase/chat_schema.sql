-- ============================================================================
-- CampusFind Messaging Schema (Supabase PostgreSQL + Realtime + RLS)
-- Run this script once in Supabase Dashboard -> SQL Editor
-- ============================================================================

-- 1. Chat Rooms (1 room per item between item owner and another user)
create table if not exists public.chat_rooms (
    id uuid primary key default gen_random_uuid(),
    item_id uuid not null references public.items(id) on delete cascade,
    owner_id uuid not null references public.users(id) on delete cascade,
    claimer_id uuid not null references public.users(id) on delete cascade,
    last_message text not null default '',
    last_message_at timestamptz not null default now(),
    owner_archived boolean not null default false,
    claimer_archived boolean not null default false,
    created_at timestamptz not null default now(),
    constraint chat_rooms_unique_participants unique (item_id, owner_id, claimer_id),
    constraint chat_rooms_distinct_users check (owner_id <> claimer_id)
);

-- 2. Chat Messages (TEXT, IMAGE, SYSTEM)
create table if not exists public.chat_messages (
    id uuid primary key default gen_random_uuid(),
    room_id uuid not null references public.chat_rooms(id) on delete cascade,
    sender_id uuid references public.users(id) on delete set null,
    type text not null default 'TEXT' check (type in ('TEXT', 'IMAGE', 'SYSTEM')),
    content text not null default '',
    image_url text,
    filename text,
    is_read boolean not null default false,
    created_at timestamptz not null default now()
);

-- 3. Indexes
create index if not exists idx_chat_rooms_owner on public.chat_rooms(owner_id, last_message_at desc);
create index if not exists idx_chat_rooms_claimer on public.chat_rooms(claimer_id, last_message_at desc);
create index if not exists idx_chat_messages_room_created on public.chat_messages(room_id, created_at asc);
create index if not exists idx_chat_messages_unread on public.chat_messages(room_id, is_read) where is_read = false;

-- 4. Trigger: keep chat_rooms.last_message & last_message_at in sync
create or replace function public.handle_new_chat_message()
returns trigger
language plpgsql
security definer
as $$
begin
    update public.chat_rooms
    set
        last_message = case
            when new.type = 'IMAGE' then 'Photo: ' || coalesce(nullif(new.content, ''), 'Attachment')
            else new.content
        end,
        last_message_at = new.created_at,
        owner_archived = false,
        claimer_archived = false
    where id = new.room_id;
    return new;
end;
$$;

drop trigger if exists on_chat_message_inserted on public.chat_messages;
create trigger on_chat_message_inserted
    after insert on public.chat_messages
    for each row
    execute function public.handle_new_chat_message();

-- 5. Row Level Security (RLS)
alter table public.chat_rooms enable row level security;
alter table public.chat_messages enable row level security;

drop policy if exists "Participants can view their chat rooms" on public.chat_rooms;
create policy "Participants can view their chat rooms"
    on public.chat_rooms for select
    using (auth.uid() = owner_id or auth.uid() = claimer_id);

drop policy if exists "Authenticated users can create chat rooms" on public.chat_rooms;
create policy "Authenticated users can create chat rooms"
    on public.chat_rooms for insert
    with check (auth.uid() = owner_id or auth.uid() = claimer_id);

drop policy if exists "Participants can update their chat rooms" on public.chat_rooms;
create policy "Participants can update their chat rooms"
    on public.chat_rooms for update
    using (auth.uid() = owner_id or auth.uid() = claimer_id);

drop policy if exists "Participants can view messages in their rooms" on public.chat_messages;
create policy "Participants can view messages in their rooms"
    on public.chat_messages for select
    using (
        exists (
            select 1 from public.chat_rooms r
            where r.id = room_id
              and (r.owner_id = auth.uid() or r.claimer_id = auth.uid())
        )
    );

drop policy if exists "Participants can send messages in their rooms" on public.chat_messages;
create policy "Participants can send messages in their rooms"
    on public.chat_messages for insert
    with check (
        (sender_id is null or sender_id = auth.uid())
        and exists (
            select 1 from public.chat_rooms r
            where r.id = room_id
              and (r.owner_id = auth.uid() or r.claimer_id = auth.uid())
        )
    );

drop policy if exists "Participants can mark messages as read" on public.chat_messages;
create policy "Participants can mark messages as read"
    on public.chat_messages for update
    using (
        exists (
            select 1 from public.chat_rooms r
            where r.id = room_id
              and (r.owner_id = auth.uid() or r.claimer_id = auth.uid())
        )
    );

-- 6. Enable Supabase Realtime on chat tables
do $$
begin
    if not exists (
        select 1 from pg_publication_tables
        where pubname = 'supabase_realtime'
          and schemaname = 'public'
          and tablename = 'chat_messages'
    ) then
        alter publication supabase_realtime add table public.chat_messages;
    end if;

    if not exists (
        select 1 from pg_publication_tables
        where pubname = 'supabase_realtime'
          and schemaname = 'public'
          and tablename = 'chat_rooms'
    ) then
        alter publication supabase_realtime add table public.chat_rooms;
    end if;
end;
$$;

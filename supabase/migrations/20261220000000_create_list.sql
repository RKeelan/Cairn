-- Creates a named list and its first membership in one transaction. Retrying with the same ID returns the same list.
create function public.create_list(list_id uuid, list_name text)
returns table (id uuid, name text, members text[])
language plpgsql security definer
set search_path = ''
as $$
declare
    me text := private.caller();
    title text := btrim(list_name);
begin
    if not exists (select 1 from public.invited i where i.email = me) then
        raise exception 'This account has not been invited' using errcode = 'CA001';
    end if;
    if title is null or char_length(title) not between 1 and 100 then
        raise exception 'List name must contain 1 to 100 characters' using errcode = '22023';
    end if;

    -- Serialize with first sign-in for this account.
    perform pg_advisory_xact_lock(hashtextextended(me, 0));

    insert into public.lists as l (id, name) values (list_id, title)
        on conflict do nothing;
    if found then
        insert into public.members (list_id, email) values (create_list.list_id, me);
    elsif not exists (select 1 from public.lists l where l.id = list_id and l.name = title and private.is_member(l.id)) then
        raise exception 'List ID is unavailable' using errcode = '23505';
    end if;

    return query
        select l.id, l.name, array(select m.email from public.members m where m.list_id = l.id order by m.added_at, m.email)
        from public.lists l where l.id = list_id;
end;
$$;

revoke execute on function public.create_list(uuid, text) from public, anon;
grant execute on function public.create_list(uuid, text) to authenticated;

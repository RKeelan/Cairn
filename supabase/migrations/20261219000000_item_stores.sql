-- Gives each item the store it is bought at, which sync() exchanges along with the rest of the item.
--
-- Apps older than this migration send their changes without a store and skip the store in what comes back. A change without one
-- keeps the store the item has, so that such an app changing an item does not take away a store another device gave it.

alter table public.items add column store text check (store <> '' and char_length(store) <= 50);

-- Takes a device's changes to a list and returns the list's revision, its members, and every item changed after the revision the
-- device last saw. A change is taken only if it is later than the item the list already has. Fails with CA002 if the caller is
-- not a member of the list.
--
-- changes is an array of {key, name, quantity, unit, status, addedAt, changedAt, store}, and the items returned have the same
-- form. quantity, unit and store are null when there is none. quantity and unit may also be left out of a change, for none; a
-- store left out keeps the one the item has.
create or replace function public.sync(list uuid, since bigint, changes jsonb)
returns jsonb
language plpgsql security definer
set search_path = ''
as $$
declare
    latest bigint;
begin
    if not private.is_member(list) then
        raise exception 'Not a member of this list' using errcode = 'CA002';
    end if;

    if jsonb_array_length(changes) > 0 then
        -- Locks the list's row, so that changes from two devices are taken one after the other.
        update public.lists l set revision = l.revision + 1 where l.id = list returning l.revision into latest;

        insert into public.items as held (list_id, key, name, quantity, unit, status, added_at, changed_at, revision, store)
        select distinct on (c.key) list, c.key, c.name, c.quantity, c.unit, c.status, c."addedAt", c."changedAt", latest,
            case
                when e.change ? 'store' then c.store
                else (select i.store from public.items i where i.list_id = list and i.key = c.key)
            end
        from jsonb_array_elements(changes) as e (change)
            cross join lateral jsonb_to_record(e.change)
                as c (key text, name text, quantity numeric, unit text, status text, "addedAt" bigint, "changedAt" bigint, store text)
        order by c.key, c."changedAt" desc
        on conflict (list_id, key) do update
            set name = excluded.name,
                quantity = excluded.quantity,
                unit = excluded.unit,
                status = excluded.status,
                added_at = excluded.added_at,
                changed_at = excluded.changed_at,
                revision = excluded.revision,
                store = excluded.store
            where excluded.changed_at > held.changed_at;
    else
        select l.revision into latest from public.lists l where l.id = list;
    end if;

    return jsonb_build_object(
        'revision', latest,
        'members', (
            select coalesce(jsonb_agg(m.email order by m.added_at, m.email), '[]'::jsonb)
            from public.members m
            where m.list_id = list
        ),
        'items', (
            select coalesce(
                jsonb_agg(jsonb_build_object(
                    'key', i.key,
                    'name', i.name,
                    'quantity', i.quantity,
                    'unit', i.unit,
                    'status', i.status,
                    'addedAt', i.added_at,
                    'changedAt', i.changed_at,
                    'store', i.store
                )),
                '[]'::jsonb
            )
            from public.items i
            where i.list_id = list and i.revision > since
        )
    );
end;
$$;

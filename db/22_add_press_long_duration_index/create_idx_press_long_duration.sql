create index idx_press_long_duration
on press ((released_at - time) desc)
include (contact_id, time, released_at)
where released_at - time >= interval '1 second';

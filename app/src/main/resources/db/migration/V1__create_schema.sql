create table rooms (
    id           bigint generated always as identity primary key,
    code         text        not null unique,
    name         text        not null,
    genre_ids    int[]       not null,
    year_from    int,
    year_to      int,
    max_runtime  int,
    provider_ids int[]       not null,
    next_page    int         not null,
    created_at   timestamptz not null default now()
);

create table members (
    id         bigint generated always as identity primary key,
    room_id    bigint      not null references rooms (id) on delete cascade,
    nickname   text        not null,
    token_hash text        not null unique,
    is_host    boolean     not null,
    joined_at  timestamptz not null default now()
);

create unique index members_room_nickname on members (room_id, lower(nickname));

create table movies (
    id           int primary key,
    title        text        not null,
    overview     text        not null,
    poster_path  text,
    release_year int,
    runtime      int,
    genre_ids    int[]       not null,
    provider_ids int[]       not null,
    rating       float8      not null,
    cached_at    timestamptz not null default now()
);

create table room_movies (
    room_id    bigint not null references rooms (id) on delete cascade,
    movie_id   int    not null references movies (id),
    position   bigint generated always as identity,
    watched_at timestamptz,
    primary key (room_id, movie_id)
);

create table votes (
    member_id bigint  not null references members (id) on delete cascade,
    room_id   bigint  not null,
    movie_id  int     not null,
    liked     boolean not null,
    primary key (member_id, movie_id),
    foreign key (room_id, movie_id) references room_movies (room_id, movie_id) on delete cascade
);

create index votes_room on votes (room_id);

-- Second line of defence on Supabase, in case this schema is ever exposed through the Data API: with RLS on
-- and no policies, only the table owner (this application) can reach the rows.
alter table rooms enable row level security;
alter table members enable row level security;
alter table movies enable row level security;
alter table room_movies enable row level security;
alter table votes enable row level security;

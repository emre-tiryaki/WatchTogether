# WatchTogether
Group movie finder

## Run

Needs JDK 17.

```bash
make run      # build, start and open http://localhost:8080
make run-db   # same, but keep the data in PostgreSQL (needs Docker)
```

`make` lists all commands. Without make:

```bash
./mvnw -B package
java -jar app/target/watchtogether.jar   # http://localhost:8080
```

By default the data is in an in-memory H2 database and is lost on restart. To keep it, use PostgreSQL. With Docker:

```bash
docker compose up -d --wait
export DATABASE_URL=jdbc:postgresql://localhost:5432/watchtogether
export DATABASE_USER=watchtogether
export DATABASE_PASSWORD=watchtogether
java -jar app/target/watchtogether.jar
```

If port 5432 is taken, set `POSTGRES_PORT` for `docker compose` and use the same port in `DATABASE_URL`.
Flyway creates the tables when the app starts.

## Try it with two tabs

A room needs at least two users, and you can play both of them in one browser. Tabs on the same address share one login,
so open each tab on a different address:

| | Tab 1 | Tab 2 |
|---|---|---|
| Address | <http://localhost:8080> | <http://127.0.0.1:8080> |
| User | for example `ayse` | for example `mehmet` |

1. Start the app with `make run`. It opens tab 1. Open tab 2 yourself.
2. In each tab, choose **Hesabın yok mu? Kayıt ol** and register a different user. The questions about your taste can be
   skipped with **Şimdilik geç**.
3. Tab 1: click **Oda kur** and note the room code.
4. Tab 2: enter the code under **Odaya katıl**. The new member appears in tab 1 without a reload.
5. Tab 1: click **Oylamayı başlat**. The voting opens in both tabs.
6. Vote for all 20 movies in both tabs. The right arrow key means "want to watch", the left one "do not want to". Each tab
   shows the progress of the other one live.
7. After the last vote, both tabs show the chosen movie.

Use the room code instead of the invite link here: the link has the address of tab 1, so it would open with the login of
tab 1. To try the link, open it in a private window or another browser.

## Environment variables

All are optional.

| Variable | Default | Meaning |
|---|---|---|
| `DATABASE_URL` | in-memory H2 | Database address. Must be in JDBC form: `jdbc:postgresql://host:5432/name`, not `postgres://...` |
| `DATABASE_USER` | `sa` | Database user |
| `DATABASE_PASSWORD` | empty | Database password |
| `TMDB_API_KEY` | empty | TMDB key. Without it the app uses the bundled movie list |
| `TMDB_BASE_URL` | `https://api.themoviedb.org/3` | TMDB address |
| `TMDB_LANGUAGE` | `tr-TR` | Language of the movie data |
| `PORT` | `8080` | HTTP port |
| `SERVER_FORWARD_HEADERS_STRATEGY` | not set | Set to `native` behind a proxy that ends TLS, otherwise WebSocket handshakes get 403, cookies lack `Secure` and the login limit cannot tell clients apart |
| `GIT_COMMIT` | `local` | Commit id of the build. `RENDER_GIT_COMMIT` wins when set |

## Movie data

Without a TMDB key the app uses the 546 movies in `app/src/main/resources/movies-seed.json`. Titles, genres and poster
addresses come from TMDB (through the Meilisearch movie dataset), ratings of the newer entries from Wikidata. The browser
loads the posters from `image.tmdb.org`, so they need an internet connection.

## Test

```bash
./mvnw -B test     # unit tests
./mvnw -B verify   # unit and integration tests, needs Docker
./mvnw -B verify -Pe2e -DskipUTs=true   # browser tests instead of the integration tests, needs Chrome
```

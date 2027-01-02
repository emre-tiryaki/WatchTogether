# WatchTogether
Group movie finder. One person opens a room, friends join with its code, everybody votes on the same 20 movies, and the
app picks the one with the fewest objections.

Java 17, Spring Boot, PostgreSQL, JUnit, Testcontainers, WireMock, Selenium, Docker, GitHub Actions, Ollama, Render.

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

`make test` picks JDK 17 by itself. With `./mvnw`, set `JAVA_HOME` to a JDK 17: Mockito does not work on JDK 25.

## CI/CD

Every push runs [`ci-cd.yml`](.github/workflows/ci-cd.yml). When a stage fails, the later ones do not start and nothing is
deployed. The results are on the summary page of the run, and the reports are attached to it.

```mermaid
flowchart LR
    commit[Code Commit] --> build[Build] --> unit[Unit Test] --> integration[Integration Test]
    integration --> e2e[E2E Test] --> agent[AI Agent Test] --> deploy[Deploy]
```

| Stage | What it does |
|---|---|
| Unit Test | Classes of the app and of the AI agent on their own |
| Integration Test | REST API, security, WebSocket events and the database, on H2 and a real PostgreSQL (Testcontainers) |
| E2E Test | Selenium drives one Chrome per user through the web page |
| AI Agent Test | A language model designs scenarios, the agent plays them against the running app |
| Deploy | Builds the image and starts it with 512 MB of memory. On `main` it also deploys to Render and waits for the new version |

## AI test agent

```mermaid
flowchart TD
    read[Read the requirements and the names of the existing tests] --> gaps[LLM: list missing cases]
    gaps --> design[LLM: design a scenario for an untested requirement]
    design --> run[Play it over the HTTP API]
    run --> check[Compare what every member sees with the rules after each step]
    check --> covered{All requirements tried?}
    covered -->|no, give feedback| design
    covered -->|yes| explore[LLM: exploratory scenarios]
    explore --> logs[Read the app log, LLM: explain failures]
    logs --> report[Report]
```

The language model designs the scenarios, but [`Oracle.java`](ai-agent/src/main/java/com/watchtogether/agent/Oracle.java)
decides whether they passed. So the model can neither stop the pipeline with an invented bug nor talk a real one away. The
rules are in [`docs/requirements.md`](docs/requirements.md). The stage also fails when fewer than 6 of the 8 were tried.

To run it, start the app with its log in a file, then the agent in a second terminal:

```bash
java -jar app/target/watchtogether.jar > app.log
```

```bash
ollama pull qwen2.5:3b
java -jar ai-agent/target/ai-agent.jar   # writes ai-test-report.md
```

`LLM_BASE_URL`, `LLM_MODEL` and `LLM_API_KEY` select another OpenAI-compatible service, here and in the pipeline.

## Deploy

[`deploy-render.sh`](.github/scripts/deploy-render.sh) creates the web service `watchtogether` (free plan, Frankfurt) in the
Render project on its first run and deploys the tested commit to it. Render builds the [`Dockerfile`](Dockerfile). Its own
auto-deploy is off, so nothing gets there without the tests.

Settings > Secrets and variables > Actions of the GitHub repository:

| Name | Kind | Meaning |
|---|---|---|
| `RENDER_API_KEY` | Secret | Render: Account Settings > API Keys |
| `DATABASE_PASSWORD` | Secret | Password of the Supabase database |
| `DATABASE_URL` | Variable | `jdbc:postgresql://<session pooler host>:5432/postgres?sslmode=require` |
| `DATABASE_USER` | Variable, optional | Default: `postgres.cywtnplyewjlvegzurrm` |
| `TMDB_API_KEY` | Secret, optional | Movies from TMDB instead of the bundled list |
| `LLM_BASE_URL`, `LLM_MODEL` | Variable, optional | Default: Ollama with `qwen2.5:3b` on the runner |
| `LLM_API_KEY` | Secret, optional | Key of that service |

The tables are in the schema `watchtogether`, which Supabase does not offer through its REST API. A free Render service sleeps
after 15 minutes without visitors, and the next visit takes a minute or more.

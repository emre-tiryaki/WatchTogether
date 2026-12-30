# WatchTogether

Grup için ortak film bulucu. Bir kişi oda kurar, arkadaşları kodla katılır, herkes filmleri tek tek oylar.
Uygulama herkesin izlemek istediği filmleri eşleşme olarak öne çıkarır, kalanları grubun tercihine göre sıralar.

- Filmler ve Türkiye'deki platform bilgisi TMDB'den gelir. TMDB anahtarı yoksa 30 filmlik demo kataloğu kullanılır.
- Tür, yıl, süre ve platform filtresi vardır. Filtreleri yalnızca odayı kuran kişi değiştirir.
- İzlenen film bir daha önerilmez, oyları grubun tür tercihini öğrenmekte kullanılmaya devam eder.

## Teknolojiler

Java 21, Spring Boot 4.2, PostgreSQL (Supabase), Flyway, JUnit, Testcontainers, WireMock, Selenium, Docker,
GitHub Actions, Ollama (veya OpenAI uyumlu herhangi bir LLM servisi).

## CI/CD akışı

Her push'ta [`ci-cd.yml`](.github/workflows/ci-cd.yml) çalışır. Bir aşama kalırsa sonrakiler başlamaz ve
deploy yapılmaz. Her aşamanın sonucu GitHub Actions özet sayfasına yazılır.

```mermaid
flowchart LR
    commit[Code Commit] --> build[Build]
    build --> unit[Unit Test]
    unit --> integration[Integration Test]
    integration --> e2e[E2E Test]
    e2e --> agent[AI Agent Test]
    agent --> deploy[Deploy]
```

| Aşama | Ne yapar |
|---|---|
| Unit Test | Eşleşme kararı, sıralama, tür tercihi, filtreler ve ajanın kural denetleyicisi |
| Integration Test | API, servis ve gerçek PostgreSQL (Testcontainers); TMDB hata, 429 ve önbellek davranışı (WireMock) |
| E2E Test | Her grup üyesi için ayrı Chrome penceresi açan Selenium senaryoları |
| AI Agent Test | Dil modelinin tasarladığı senaryoları çalışan uygulamada dener |
| Deploy | Test edilen jar'dan imaj üretir ve dener. `main`'de imajı GHCR'a gönderir, tanımlıysa Render'a deploy edip yeni sürümün açıldığını doğrular |

## AI test ajanı

```mermaid
flowchart TD
    read[Gereksinimleri ve mevcut test adlarını oku] --> gaps[LLM: eksik durumları listele]
    gaps --> design[LLM: denenmemiş bir gereksinim için senaryo tasarla]
    design --> run[Senaryoyu HTTP API üzerinden çalıştır]
    run --> check[Her adımda her üyenin ekranını kurallarla karşılaştır]
    check --> covered{Hepsi denendi mi?}
    covered -->|hayır, sonucu geri bildir| design
    covered -->|evet| explore[LLM: keşif senaryoları]
    explore --> logs[Uygulama logunu incele]
    logs --> report[Rapor]
```

Dil modeli senaryoyu tasarlar, eksikleri yorumlar ve hata olursa logdan olası nedeni çıkarır. Bir senaryonun
geçip geçmediğine ise [`Oracle.java`](ai-agent/src/main/java/com/watchtogether/agent/Oracle.java) karar verir.
Modelin uydurduğu bir hata bu yüzden pipeline'ı durduramaz, gözden kaçırdığı bir hata da pipeline'ı geçiremez.

Kurallar [`docs/requirements.md`](docs/requirements.md) dosyasındadır. Ajan 8 gereksinimden en az 6'sını
deneyemezse aşama kalır.

## Yerelde çalıştırma

Java 21, Maven, Docker ve Chrome gerekir.

```bash
mvn package
docker compose up --build        # http://localhost:8080
```

Testler:

```bash
mvn test                         # unit
mvn verify -pl app -Pintegration # integration
mvn verify -pl app -Pe2e         # Selenium
```

AI ajanı (uygulama çalışırken):

```bash
ollama pull qwen2.5:3b
docker compose logs --no-log-prefix app > app.log
java -jar ai-agent/target/ai-agent.jar
```

## Ayarlar

Uygulama:

| Değişken | Açıklama |
|---|---|
| `TMDB_TOKEN` | TMDB "API Read Access Token". Boşsa demo kataloğu |
| `DATABASE_URL` | `jdbc:postgresql://<pooler-host>:5432/postgres?sslmode=require` |
| `DATABASE_USER`, `DATABASE_PASSWORD` | Kullanıcı `postgres.cywtnplyewjlvegzurrm`, parola Supabase veritabanı parolası |

Supabase projesi `watchtogether` (`cywtnplyewjlvegzurrm`, Frankfurt). Bağlantı adresini **Connect > Session pooler**
ekranından al; doğrudan bağlantı adresi yalnızca IPv6 ile çalışır. Tabloları uygulama ilk açılışta Flyway ile
`watchtogether` şemasında oluşturur. Bu şema Supabase'in public API'sine kapalıdır, tablolarda ayrıca RLS açıktır.

GitHub deposu (Settings > Secrets and variables > Actions), hepsi isteğe bağlı:

| Ad | Tür | Açıklama |
|---|---|---|
| `DATABASE_PASSWORD` | Secret | Supabase veritabanı parolası. Tanımlıysa her deploy önce Supabase şemasını günceller ve bağlantıyı doğrular |
| `DATABASE_URL` | Variable | `jdbc:postgresql://<pooler-host>:5432/postgres?sslmode=require`. Parola tanımlıysa gereklidir |
| `DATABASE_USER` | Variable | Varsayılan: `postgres.cywtnplyewjlvegzurrm` |
| `RENDER_DEPLOY_HOOK_URL` | Secret | Render web servisinin deploy hook adresi |
| `APP_URL` | Variable | Canlı adres, deploy sonrası doğrulama için. Hook tanımlıysa gereklidir |
| `LLM_BASE_URL`, `LLM_MODEL` | Variable | OpenAI uyumlu servis. Boşsa runner üzerinde Ollama ile `qwen2.5:3b` |
| `LLM_API_KEY` | Secret | Bu servisin anahtarı |

Render'da servisi "Existing Image" ile `ghcr.io/emre-tiryaki/watchtogether:latest` üzerinden oluştur ve yukarıdaki
uygulama değişkenlerini orada tanımla.

## Atıf

Bu ürün TMDB API'sini kullanır ancak TMDB tarafından onaylanmamıştır. Platform bilgileri JustWatch'tan gelir.

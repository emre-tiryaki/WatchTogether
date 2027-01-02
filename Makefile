# The backend also serves the frontend, so one process runs both.
PORT ?= 8080
# Not 5432, which a PostgreSQL on this machine often uses already.
POSTGRES_PORT ?= 5433
OPEN ?= xdg-open
export PORT POSTGRES_PORT

# The project targets JDK 17. Use it when it is installed, even if another JDK is the default.
JDK17 := $(wildcard /usr/lib/jvm/java-17-openjdk)
ifneq ($(JDK17),)
export JAVA_HOME := $(JDK17)
endif
JAVA := $(if $(JAVA_HOME),$(JAVA_HOME)/bin/java,java)

URL := http://localhost:$(PORT)
JAR := app/target/watchtogether.jar

.DEFAULT_GOAL := help
.PHONY: help run run-db build test db-up db-down check-port

help: ## Show the commands
	@awk -F ':.*## ' '/^[a-z-]+:.*## / {printf "make %-9s %s\n", $$1, $$2}' $(MAKEFILE_LIST)

run: check-port build ## Start the app and open it in the browser, data is lost on exit
	@unset DATABASE_URL DATABASE_USER DATABASE_PASSWORD; $(call start)

run-db: export DATABASE_URL := jdbc:postgresql://localhost:$(POSTGRES_PORT)/watchtogether
run-db: export DATABASE_USER := watchtogether
run-db: export DATABASE_PASSWORD := watchtogether
run-db: check-port build db-up ## Same as run, but keep the data in PostgreSQL (needs Docker)
	@$(call start)

build: ## Build the jar without running the tests
	./mvnw -B -q package -DskipUTs=true

test: ## Run the unit tests
	./mvnw -B test

db-up: ## Start PostgreSQL
	docker compose up -d --wait

db-down: ## Stop PostgreSQL, the data is kept
	docker compose down

check-port:
	@if curl -s -o /dev/null $(URL); then echo "Port $(PORT) is in use. Stop that program or run: make <command> PORT=8081"; exit 1; fi

# Opens the browser once the app answers. exec lets Ctrl+C reach the app directly.
define start
(for i in $$(seq 60); do \
	if curl -sf -o /dev/null $(URL); then $(OPEN) $(URL) >/dev/null 2>&1; exit; fi; sleep 1; \
done) & \
exec $(JAVA) -jar $(JAR)
endef

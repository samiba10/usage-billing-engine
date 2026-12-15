# One entry point for every common task.
MVN := mvn -B -ntp

.PHONY: help test up down logs docs ui simulate bench

help:   ## List targets
	@grep -E '^[a-z-]+:.*##' $(MAKEFILE_LIST) | awk -F':.*## ' '{printf "  %-8s %s\n", $$1, $$2}'

test:   ## All tests + JaCoCo (Docker must be running: Testcontainers)
	$(MVN) verify

up:     ## Postgres + app in Docker -> API :8080
	docker compose up --build -d
	@echo "Waiting for the app..." && until curl -sf localhost:8080/actuator/health >/dev/null; do sleep 3; done && echo "Ready"

down:   ## Stop the stack (keeps data)
	docker compose down

logs:   ## Follow the logs
	docker compose logs -f --tail=50

ui:     ## Dashboard dev server on :5173 (API from `make up` on :8080)
	cd frontend && npm install && npm run dev

simulate: ## Seeded usage simulator against :8080 (ARGS="--customers 50 --days 45 --seed 42 --settle")
	cd simulator && npm ci --silent && node src/cli.ts $(ARGS)

bench:  ## k6 benchmarks (stack with the close scheduler off) -> bench/results/<date>-<host>.json
	bash bench/run.sh

docs:   ## Docs site on :8000
	pip install -q -r docs/requirements.txt && mkdocs serve -a localhost:8000

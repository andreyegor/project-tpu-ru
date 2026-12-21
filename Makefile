.DEFAULT_GOAL := help

PNPM ?= pnpm
SBT ?= sbt
PYTHON ?= python3
FRONTEND_TEST ?= test
STAND = python3 infra/local/local-stand.py

.PHONY: help init up down restart status config logs seed smoke install generate-api check-api \
        coverage coverage-backend coverage-frontend-main coverage-frontend-admin coverage-infra \
        test test-infra test-backend test-backend-integration test-frontend-main test-frontend-admin build build-frontend-main build-frontend-admin \
        test-frontend test-admin build-frontend build-admin

help:
	@echo "Local stack: make init config up status seed smoke logs restart down"
	@echo "Development: make install test coverage build generate-api check-api"

init config status logs restart seed smoke:
	$(STAND) $@

up:
	$(STAND) start

down:
	$(STAND) stop

install:
	$(PNPM) install --frozen-lockfile

generate-api:
	cd apps/backend && $(SBT) "runMain ru.tpu.project.app.run.GenerateOpenApi"
	$(PNPM) run generate:api

check-api: generate-api
	git ls-files --error-unmatch contracts/openapi.yaml packages/api-client/src/schema.ts > /dev/null
	git diff --exit-code -- contracts/openapi.yaml packages/api-client/src/schema.ts

test: test-infra test-backend test-frontend-main test-frontend-admin

test-infra:
	$(PYTHON) -m unittest discover -s infra/local/tests

test-backend:
	cd apps/backend && $(SBT) test

test-backend-integration:
	cd apps/backend && bash scripts/with-test-postgres.sh $(SBT) "testOnly *PostgresIntegrationSpec"

test-frontend-main:
	$(PNPM) --dir apps/frontend-main run type-check
	$(PNPM) --dir apps/frontend-main run check:fsd
	$(PNPM) --dir apps/frontend-main run $(FRONTEND_TEST)

test-frontend-admin:
	$(PNPM) --dir apps/frontend-admin run type-check
	$(PNPM) --dir apps/frontend-admin run $(FRONTEND_TEST)

coverage: coverage-backend coverage-frontend-main coverage-frontend-admin

coverage-infra: export COVERAGE_FILE := target/.coverage-infra
coverage-infra:
	mkdir -p target
	$(PYTHON) -m coverage run --include='infra/local/*' --omit='infra/local/tests/*' -m unittest discover -s infra/local/tests
	$(PYTHON) -m coverage html -d target/coverage-infra
	$(PYTHON) -m coverage report --show-missing --fail-under=95

coverage-backend:
	$(PYTHON) -m unittest discover -s apps/backend/scripts
	cd apps/backend && bash scripts/with-test-postgres.sh $(SBT) clean coverage test coverageReport
	$(PYTHON) apps/backend/scripts/line-coverage.py apps/backend/target/scala-*/scoverage-report/scoverage.xml --minimum 90

coverage-frontend-main coverage-frontend-admin:
	$(PNPM) --dir apps/$(@:coverage-%=%) run test:coverage

build: build-frontend-main build-frontend-admin

build-frontend-main build-frontend-admin:
	$(PNPM) --dir apps/$(@:build-%=%) run build

# Keep existing local scripts working.
test-frontend: test-frontend-main
test-admin: test-frontend-admin
build-frontend: build-frontend-main
build-admin: build-frontend-admin

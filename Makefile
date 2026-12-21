.DEFAULT_GOAL := help

PNPM ?= pnpm
SBT ?= sbt
STAND = python3 infra/local/local-stand.py

.PHONY: help init up down restart status config logs seed smoke install generate-api check-api \
        test test-backend test-frontend-main test-frontend-admin build build-frontend-main build-frontend-admin \
        test-frontend test-admin build-frontend build-admin

help:
	@echo "Local stack: make init config up status seed smoke logs restart down"
	@echo "Development: make install test build generate-api check-api"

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

test: test-backend test-frontend-main test-frontend-admin

test-backend:
	cd apps/backend && $(SBT) test

test-frontend-main:
	$(PNPM) --dir apps/frontend-main run type-check
	$(PNPM) --dir apps/frontend-main run check:fsd
	$(PNPM) --dir apps/frontend-main test

test-frontend-admin:
	$(PNPM) --dir apps/frontend-admin run type-check

build: build-frontend-main build-frontend-admin

build-frontend-main build-frontend-admin:
	$(PNPM) --dir apps/$(@:build-%=%) run build

# Keep existing local scripts working.
test-frontend: test-frontend-main
test-admin: test-frontend-admin
build-frontend: build-frontend-main
build-admin: build-frontend-admin

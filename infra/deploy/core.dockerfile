# syntax=docker/dockerfile:1
FROM node:26-alpine AS builder
WORKDIR /builder
# Same source revision as Core 2.4.0, including both npm lockfiles.
ADD https://github.com/moghtech/komodo.git#92fd75dedf355ed0f92bfcdcb8e3fa32ce869451 .
RUN cd client/core/ts && npm ci && npm run build
WORKDIR /builder/ui
RUN npm ci
COPY subpath.mjs /builder/ui/subpath.mjs
RUN node subpath.mjs && npm run build -- --base=/deploy/

FROM ghcr.io/moghtech/komodo-core:2.4.0
COPY --from=builder /builder/ui/dist /app/dev-ui
ENV KOMODO_UI_PATH=/app/dev-ui

FROM node:22-alpine@sha256:83d923b3c7447fd998cbada9d918d67f64efc7375a104f4ce681f0e8cd496400 AS workspace
WORKDIR /work
RUN npm install -g --no-audit --no-fund pnpm@10.34.10 && chown node:node /work
COPY --chown=node:node package.json pnpm-lock.yaml pnpm-workspace.yaml ./
COPY --chown=node:node packages/ ./packages/
COPY --chown=node:node apps/frontend-main/ ./apps/frontend-main/
COPY --chown=node:node apps/frontend-admin/ ./apps/frontend-admin/
USER node
ENV CI=true
RUN pnpm install --frozen-lockfile
ARG TPU_OAUTH_CLIENT_ID
RUN test -n "$TPU_OAUTH_CLIENT_ID"
ENV VITE_API_BASE_URL=/api VITE_TPU_OAUTH_CLIENT_ID=$TPU_OAUTH_CLIENT_ID VITE_OAUTH_AUTHORIZE_URL=https://oauth.tpu.ru/authorize

FROM workspace AS storefront
RUN cp apps/frontend-main/.env.example apps/frontend-main/.env.production && pnpm --filter @tpu/frontend-main run build

FROM workspace AS admin
RUN cp apps/frontend-admin/.env.example apps/frontend-admin/.env.production && pnpm --filter @tpu/frontend-admin run build

FROM nginx:1.27-alpine
COPY infra/dev/web.conf /etc/nginx/conf.d/default.conf
COPY --from=storefront /work/apps/frontend-main/dist/ /srv/frontend/
COPY --from=admin /work/apps/frontend-admin/dist/ /srv/admin/
COPY contracts/openapi.yaml /srv/openapi.yaml

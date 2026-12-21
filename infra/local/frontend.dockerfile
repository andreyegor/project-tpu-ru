FROM node:22-alpine
WORKDIR /app

COPY package.json pnpm-lock.yaml pnpm-workspace.yaml ./
COPY apps/frontend-main/package.json ./apps/frontend-main/
COPY apps/frontend-admin/package.json ./apps/frontend-admin/
COPY packages/api-client/package.json ./packages/api-client/
COPY packages/eslint-config/package.json ./packages/eslint-config/
COPY packages/ui/package.json ./packages/ui/
COPY packages/test-utils/package.json ./packages/test-utils/
RUN npm install -g --no-fund --no-audit "$(node -p 'require("./package.json").packageManager')" && \
    pnpm install --frozen-lockfile

COPY apps/frontend-main/tsconfig*.json ./apps/frontend-main/
COPY apps/frontend-admin/tsconfig*.json ./apps/frontend-admin/

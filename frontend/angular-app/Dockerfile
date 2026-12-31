# syntax=docker/dockerfile:1
# ---- build ----
FROM node:26-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run build -- --configuration production

# ---- runtime ----
FROM node:26-alpine AS runtime
ENV NODE_ENV=production PORT=4000
WORKDIR /app
# Patch OS packages and drop package managers that the self-contained SSR bundle does not need.
RUN apk upgrade --no-cache \
    && rm -rf /usr/local/lib/node_modules /opt/yarn-* \
    /usr/local/bin/npm /usr/local/bin/npx /usr/local/bin/corepack \
    /usr/local/bin/yarn /usr/local/bin/yarnpkg
# The SSR bundle is self-contained (dependencies are inlined by the Angular builder).
COPY --from=build --chown=node:node /app/dist/engineering-portfolio ./dist/engineering-portfolio
USER node
EXPOSE 4000
HEALTHCHECK --interval=30s --timeout=3s --start-period=10s --retries=3 \
  CMD wget -qO- http://127.0.0.1:4000/health || exit 1
CMD ["node", "dist/engineering-portfolio/server/server.mjs"]

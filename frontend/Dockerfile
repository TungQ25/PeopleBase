# syntax=docker/dockerfile:1
FROM node:24-bookworm-slim AS development
WORKDIR /workspace/frontend
COPY docker/dev.sh /usr/local/bin/peoplebase-dev
RUN sed -i 's/\r$//' /usr/local/bin/peoplebase-dev && chmod +x /usr/local/bin/peoplebase-dev
EXPOSE 5173
ENTRYPOINT ["peoplebase-dev"]

FROM node:24-bookworm-slim AS build
WORKDIR /build
COPY package.json package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci
COPY index.html tsconfig*.json vite.config.ts ./
COPY public/ public/
COPY src/ src/
# API paths already include /api; slash becomes same-origin in client.ts.
ENV VITE_API_BASE_URL=/
RUN npm run build

FROM nginx:stable-alpine AS production
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /build/dist/ /usr/share/nginx/html/
EXPOSE 80
HEALTHCHECK --interval=10s --timeout=5s --start-period=10s --retries=3 \
    CMD wget -q -O /dev/null http://127.0.0.1/healthz || exit 1

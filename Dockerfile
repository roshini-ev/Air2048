# syntax=docker/dockerfile:1

# Stage 1: Compile core Java 21 GameEngine & GestureController to ES2015 JS via TeaVM
FROM maven:3.9.9-eclipse-temurin-21 AS teavm-builder
WORKDIR /build

COPY web-engine/pom.xml web-engine/pom.xml
COPY web-engine/src web-engine/src
COPY src/main/java/com/air2048/game src/main/java/com/air2048/game
COPY src/main/java/com/air2048/gesture src/main/java/com/air2048/gesture
COPY src/main/java/com/air2048/model src/main/java/com/air2048/model

RUN mvn -f web-engine/pom.xml -B process-classes

# Stage 2: Bundle Vite web application + self-hosted MediaPipe assets
FROM node:22-alpine AS web-builder
WORKDIR /build/web

COPY web/package.json web/package-lock.json ./
RUN npm ci

COPY web/ ./
COPY --from=teavm-builder /build/web/src/generated/air2048-engine.js ./src/generated/air2048-engine.js

ARG VITE_BASE_PATH=/
ENV VITE_BASE_PATH=${VITE_BASE_PATH}

RUN npm run build

# Stage 3: Lightweight production Nginx static server
FROM nginx:1.27-alpine AS runtime
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=web-builder /build/web/dist /usr/share/nginx/html

EXPOSE 80

HEALTHCHECK --interval=30s --timeout=3s --start-period=5s --retries=3 \
  CMD wget -qO- http://127.0.0.1/healthz || exit 1

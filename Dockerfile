# --- Build stage ---
FROM node:22-bookworm-slim AS builder

ARG APP_VERSION=1.7.18
ENV APP_VERSION=${APP_VERSION}

WORKDIR /app

# Install build dependencies for native modules (better-sqlite3)
RUN apt-get update && apt-get install -y --no-install-recommends \
    python3 \
    make \
    g++ \
    && rm -rf /var/lib/apt/lists/*

COPY package*.json ./
RUN npm ci

COPY . .
RUN npm run build
RUN npm prune --production

# --- Production runner stage ---
FROM node:22-bookworm-slim AS runner

ARG APP_VERSION=1.7.18

WORKDIR /app

ENV NODE_ENV=production \
    PORT=3000 \
    DATA_DIR=/app/data \
    BODY_SIZE_LIMIT=Infinity \
    NODE_OPTIONS="--no-network-family-autoselection" \
    APP_VERSION=${APP_VERSION}

# Install python3 + 3MB yt-dlp script (reuses bundled ffmpeg-static from node_modules)
RUN apt-get update && apt-get install -y --no-install-recommends python3 curl ca-certificates \
    && curl -fSL "https://github.com/yt-dlp/yt-dlp/releases/latest/download/yt-dlp" -o /usr/local/bin/yt-dlp \
    && chmod a+rx /usr/local/bin/yt-dlp \
    && apt-get purge -y --auto-remove curl \
    && rm -rf /var/lib/apt/lists/*

# Create data directory
RUN mkdir -p /app/data

# Copy built application and production dependencies from builder
COPY --from=builder /app/package.json ./package.json
COPY --from=builder /app/node_modules ./node_modules
COPY --from=builder /app/build ./build
COPY --from=builder /app/static ./static

EXPOSE 3000

VOLUME ["/app/data"]

CMD ["node", "build/index.js"]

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

# Copy slim static ffmpeg binary (audio extraction & FLAC conversion)
COPY --from=mwader/static-ffmpeg:7.1 /ffmpeg /usr/local/bin/ffmpeg

# Install standalone yt-dlp binary (no python3 runtime needed)
RUN apt-get update && apt-get install -y --no-install-recommends curl ca-certificates \
    && ARCH=$(uname -m) \
    && if [ "$ARCH" = "aarch64" ]; then BIN="yt-dlp_linux_aarch64"; else BIN="yt-dlp_linux"; fi \
    && curl -fSL "https://github.com/yt-dlp/yt-dlp/releases/latest/download/${BIN}" -o /usr/local/bin/yt-dlp \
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

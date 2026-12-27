# Build stage
FROM node:22-alpine AS builder

WORKDIR /app

# Install dependencies
COPY package.json package-lock.json ./
RUN npm ci

# Copy source code and build the application
COPY . .
RUN npm run build

# Runtime stage
FROM nginx:alpine

# Remove default nginx static assets
RUN rm -rf /usr/share/nginx/html/*

# Copy both default HTTP config and production TLS config
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY nginx.ssl.conf /etc/nginx/nginx.ssl.conf

# Automatically activate TLS config if certificates are mounted under /etc/nginx/certs
RUN printf '#!/bin/sh\nif [ -f /etc/nginx/certs/server.crt ] && [ -f /etc/nginx/certs/server.key ]; then\n  cp /etc/nginx/nginx.ssl.conf /etc/nginx/conf.d/default.conf\nfi\n' > /docker-entrypoint.d/15-enable-tls.sh && chmod +x /docker-entrypoint.d/15-enable-tls.sh

# Copy the built assets from the builder stage
COPY --from=builder /app/dist /usr/share/nginx/html

EXPOSE 80 443

CMD ["nginx", "-g", "daemon off;"]

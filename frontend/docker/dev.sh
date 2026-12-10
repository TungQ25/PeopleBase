#!/bin/sh
set -eu
cd /workspace/frontend
# node_modules is a Linux named volume; remember which lockfile populated it.
checksum=$(sha256sum package.json package-lock.json | sha256sum | cut -d ' ' -f 1)
saved=$(cat node_modules/.peoplebase-lock 2>/dev/null || true)
if [ "$checksum" != "$saved" ] || [ ! -x node_modules/.bin/vite ]; then
    npm ci
    printf '%s\n' "$checksum" > node_modules/.peoplebase-lock
fi
exec npm run dev -- --host 0.0.0.0 --port 5173 --strictPort

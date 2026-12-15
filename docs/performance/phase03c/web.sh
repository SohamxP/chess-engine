#!/bin/bash
set -eu
d="$PWD/docs/performance/phase03c"
cd target/validation/web
node --version > "$d/web-versions.txt"
npm ls --depth=0 >> "$d/web-versions.txt"
npm test > "$d/web-test.log" 2>&1
npm run build > "$d/web-build.log" 2>&1
# Reuse the local headless Chromium if supplied. Start only loopback servers.
cat > playwright.local.ts <<'CONFIG'
import config from './playwright.config';
const [spring, vite] = config.webServer as any[];
export default {
  ...config,
  reporter: 'list',
  use: { ...config.use, launchOptions: { executablePath: process.env.LOCAL_CHROMIUM } },
  webServer: [
    {...spring, command: 'java -jar ../chess-engine-1.0.0.jar --server.address=127.0.0.1', reuseExistingServer:false},
    {...vite, reuseExistingServer:false},
  ]
};
CONFIG
NODE_OPTIONS=--dns-result-order=ipv4first npx --no-install playwright test --config playwright.local.ts > "$d/web-e2e.log" 2>&1

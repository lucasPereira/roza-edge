import { defineConfig } from "@playwright/test"

export default defineConfig({
  testDir: "./e2e",
  outputDir: "../build/playwright",
  use: {
    baseURL: process.env.ROZA_BASE_URL ?? "http://127.0.0.1:8080",
    channel: process.env.PLAYWRIGHT_CHANNEL,
  },
})

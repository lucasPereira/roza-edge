import { defineConfig } from "@playwright/test"

const githubActions = process.env.GITHUB_ACTIONS === "true"
const baseURL = process.env.ROZA_BASE_URL ?? "http://127.0.0.1:8080"

export default defineConfig({
  testDir: "./e2e",
  outputDir: "../build/playwright",
  reporter: githubActions
    ? [["list"], ["html", { outputFolder: "../build/playwright-report", open: "never" }]]
    : undefined,
  webServer: githubActions ? {
    cwd: "../backend/build",
    command: "java -jar libs/roza-edge.jar > backend.log 2>&1",
    env: { ROZA_WORKSPACES: "e2e-workspaces" },
    url: baseURL,
    gracefulShutdown: { signal: "SIGTERM", timeout: 10_000 },
  } : undefined,
  use: {
    baseURL,
    channel: process.env.PLAYWRIGHT_CHANNEL,
    screenshot: githubActions ? "only-on-failure" : "off",
    trace: githubActions ? "retain-on-failure" : "off",
  },
})

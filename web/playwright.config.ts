import { defineConfig } from "@playwright/test";

// Expects the app on port 5090.
export default defineConfig({
  testDir: "e2e",
  timeout: 60_000,
  fullyParallel: true,
  reporter: process.env.CI ? "github" : "list",
  use: { baseURL: process.env.E2E_URL ?? "http://localhost:5090", viewport: { width: 1280, height: 860 }, trace: "retain-on-failure", contextOptions: { reducedMotion: "reduce" } },
});

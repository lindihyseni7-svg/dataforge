import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

export default defineConfig({
  plugins: [react()],
  // Built into the folder that Spring serves. Nothing is put into the page as data, because the security policy forbids it.
  build: { outDir: "../src/main/resources/static", emptyOutDir: true, assetsInlineLimit: 0 },
  server: { proxy: { "/api": "http://localhost:8080" } },
});

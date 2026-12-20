import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";
import tailwindcss from "@tailwindcss/vite";

// `npm run dev`   -> website on :5173, API calls proxied to Kosh on :8080
// `npm run build` -> writes straight into the Spring Boot app, which then serves it on :8080
export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: 5173,
    proxy: { "/v1": "http://localhost:8080", "/actuator": "http://localhost:8080" },
  },
  build: {
    outDir: "../src/main/resources/static",
    emptyOutDir: true,
  },
});

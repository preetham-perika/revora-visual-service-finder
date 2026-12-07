# Revora Visual Service Finder (`revora-lens`)

Google Lens-style visual home-service recognition, diagnostic assistant, and live service redirection for **THE REVORA | Home Services in Hyderabad** (`https://www.therevora.in`).

- **Backend:** Java 21 + Spring Boot 3.4 + Google Gemini Vision (`gemini-3.5-flash-lite` with fast `gemini-3.1-flash-lite` / `gemini-flash-lite-latest` failover)
- **Frontend:** React + Vite + Tailwind CSS (`Upload a Photo`, `Take a Photo` 6s WebRTC camera modal, scanning animation, 15s auto-redirect, `Retry` button, hybrid `ILLUSTRATION_IMAGE` & `MULTIPLE_ISSUES` selection, inline assistant chat, booking form)
- **Full Flow, Env Setup & API Docs:** See [end_to_end_flow.md](./end_to_end_flow.md)

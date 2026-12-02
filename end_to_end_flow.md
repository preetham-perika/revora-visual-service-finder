# THE REVORA — Visual Service Finder (Revora Lens) End-to-End Flow

Complete architecture, API specification, and integration guide for **Revora Lens** — a Google Lens-style visual problem analyzer and service router built for **THE REVORA (Home Services in Hyderabad)**.

---

## 1. High-Level Architecture

```
┌────────────────────────────────────────────────────────────────────────────┐
│                        Frontend (React + Vite + Tailwind)                  │
│                                                                            │
│  RevoraLensSection (Deep Teal Banner matching live UI)                     │
│   ├─ Upload a Photo (File Picker / Drag & Drop)                            │
│   ├─ Take a Photo (Live WebRTC getUserMedia Camera Modal)                  │
│   ├─ Google Lens Scan Animation + Confidence & Safety Tip                  │
│   ├─ Auto-Redirect Countdown -> /services/{slug}?analysisId=...            │
│   │                              OR https://therevora.in/#services         │
│   └─ Inline Follow-up Assistant Chat                                       │
└───────────────────────────────────┬────────────────────────────────────────┘
                                    │ HTTP / Multipart / JSON (/api/v1/*)
                                    ▼
┌────────────────────────────────────────────────────────────────────────────┐
│                     Backend (Java 21 + Spring Boot 3.4)                    │
│                                                                            │
│  RevoraLensController (/api/v1)                                            │
│   ├─ POST /lens/analyze   -> LensAnalysisService -> GeminiVisionService    │
│   ├─ POST /lens/chat      -> LensChatService                               │
│   ├─ GET  /services/{slug}-> ServiceCatalogService (11 Revora Services)    │
│   └─ POST /bookings       -> BookingService                                │
└───────────────────────────────────┬────────────────────────────────────────┘
                                    │ HTTPS (Base64 inline_data + JSON Schema)
                                    ▼
┌────────────────────────────────────────────────────────────────────────────┐
│               Google Gemini Vision API (gemini-2.0-flash)                  │
│  (Automatic LOCAL_FALLBACK classifier if GEMINI_API_KEY is not set)        │
└────────────────────────────────────────────────────────────────────────────┘
```

---

## 2. End-to-End Visual Redirection Sequence

```mermaid
sequenceDiagram
    actor User as Homeowner (Hyderabad)
    participant UI as RevoraLensSection (React)
    participant API as RevoraLensController (Spring Boot)
    participant Lens as LensAnalysisService
    participant Gemini as GeminiVisionService
    participant Catalog as ServiceCatalogService

    User->>UI: Clicks "Upload a Photo" or "Take a Photo"
    UI->>UI: Shows image preview + Google Lens scan animation
    UI->>API: POST /api/v1/lens/analyze (multipart image + optional hint)
    API->>Lens: analyze(image, hint)
    Lens->>Lens: Validate MIME (JPG/PNG/WEBP/HEIC) & size (<=10MB)
    Lens->>Gemini: analyzeImage(bytes, mimeType, filename, hint)
    alt GEMINI_API_KEY configured
        Gemini->>Gemini: POST models/gemini-2.0-flash:generateContent (inline_data)
    else Local Fallback Mode
        Gemini->>Catalog: matchFromText(filename + hint)
    end
    Gemini-->>Lens: VisionClassificationResult (slug, severity, confidence, safetyTip)
    Lens->>Catalog: Resolve primary + up to 2 alternative services
    Lens-->>API: ImageAnalysisResponse (analysisId, matchedService, redirectTarget)
    API-->>UI: 200 OK JSON
    alt needsClarification == false
        UI->>UI: Starts 4s auto-redirect countdown ("Stay Here" or "Go to Service")
        UI->>User: Redirects to /services/{slug}?analysisId=... (or therevora.in)
    else needsClarification == true
        UI->>User: Opens inline Revora Assistant to ask clarifying question
    end
```

---

## 3. Service Catalog Mapping (THE REVORA Hyderabad)

| Slug | Pillar | Service Name | Starting Price | Visual Triggers |
| :--- | :--- | :--- | :---: | :--- |
| `plumbing` | FIX | Plumbing & Leak Repair | ₹299 | Leaking pipe, dripping tap, under-sink P-trap, flush leak |
| `electrical` | FIX | Electrical Repairs & Fixtures | ₹249 | Burnt socket, sparking switchboard, broken ceiling fan, MCB |
| `ac-care` | FIX | AC Care & Power-Jet Service | ₹599 | AC indoor water drip, frosted coils, dusty filter |
| `carpentry` | FIX | Carpentry & Hardware Fix | ₹299 | Broken cabinet hinge, sagging door, broken lock/drawer |
| `home-appliances` | FIX | Home Appliance Repair | ₹349 | Washing machine error, geyser fault, RO leak, chimney |
| `bathroom-care` | CLEAN | Bathroom Care & Descaling | ₹499 | Hard-water limescale on glass/taps, tile grout stains |
| `deep-cleaning` | CLEAN | Deep Cleaning (Home, Kitchen & Sofa) | ₹999 | Kitchen oil grease, sofa/mattress stain, grime |
| `revora-shield` | CARE | Revora Shield (Preventive & Damp Check) | ₹599 | Wall dampness, bubbling paint, black mold/seepage |
| `tech-care` | CARE | Tech Care & Smart Home Setup | ₹449 | Router fault lights, CCTV/smart lock setup, messy cables |
| `aqua-care` | CARE | Aqua Care (Aquarium Maintenance) | ₹699 | Algae on fish tank glass, cloudy aquarium water |
| `revora-trust` | CARE | Revora Trust (Vacant Home Care) | ₹1,499 | Vacant apartment monitoring, balcony upkeep |

---

## 4. Backend REST API Reference

Base URL: `http://localhost:8080/api/v1`  
Interactive Swagger UI: `http://localhost:8080/swagger-ui.html`

### 4.1 `GET /api/v1/health`
Returns service status, active vision mode (`GEMINI_VISION` or `LOCAL_FALLBACK`), redirect mode, and catalog count.

### 4.2 `POST /api/v1/lens/analyze`
Analyzes an uploaded or camera-captured photo and returns the matched Revora service plus redirection target.
- **Content-Type:** `multipart/form-data`
- **Fields:**
  - `image` *(required)*: `JPG`, `PNG`, `WEBP`, `HEIC`, or `HEIF` (max 10 MB)
  - `hint` *(optional)*: Short user note (e.g., `"water dripping under kitchen sink"`)

**Sample `curl`:**
```bash
curl -X POST http://localhost:8080/api/v1/lens/analyze \
  -F "image=@/path/to/leaking-pipe.jpg" \
  -F "hint=leaking pipe under sink"
```

**Sample Response (`200 OK`):**
```json
{
  "analysisId": "rev-a1b2c3d4",
  "analysisMode": "GEMINI_VISION",
  "detectedIssue": "Leaking under-sink PVC P-trap joint",
  "visualSummary": "Visible water droplets collecting around the threaded sink drain coupling.",
  "severity": "HIGH",
  "confidence": 0.94,
  "needsClarification": false,
  "clarifyingQuestion": "",
  "recommendedAction": "Schedule a verified Revora Plumbing & Leak Repair visit (45 - 90 mins).",
  "safetyTip": "Close the angle valve or main supply near the fixture and place a bucket underneath.",
  "matchedService": {
    "id": "srv-plumbing",
    "slug": "plumbing",
    "name": "Plumbing & Leak Repair",
    "pillar": "FIX",
    "startingPriceInr": 299,
    "estimatedDuration": "45 - 90 mins",
    "matchScore": 0.94,
    "redirectPath": "/services/plumbing",
    "externalUrl": "https://therevora.in/#services"
  },
  "alternativeServices": [
    { "slug": "revora-shield", "name": "Revora Shield (Preventive & Damp Check)" }
  ],
  "redirectTarget": {
    "mode": "internal",
    "internalPath": "/services/plumbing?analysisId=rev-a1b2c3d4",
    "externalUrl": "https://therevora.in/#services",
    "autoRedirectSeconds": 4
  }
}
```

### 4.3 `POST /api/v1/lens/chat`
Follow-up assistant chat grounded in the `analysisId` and matched service.
```json
{
  "analysisId": "rev-a1b2c3d4",
  "currentServiceSlug": "plumbing",
  "message": "What is included in this plumbing visit?"
}
```

### 4.4 `GET /api/v1/services` & `GET /api/v1/services/{slug}`
Lists all Revora services or fetches details for the redirected service page.

### 4.5 `POST /api/v1/bookings`
Submits a booking request directly from the redirected `/services/{slug}` page.
```json
{
  "serviceSlug": "plumbing",
  "analysisId": "rev-a1b2c3d4",
  "customerName": "Hruday",
  "phone": "9876543210",
  "locality": "Gachibowli, Hyderabad",
  "preferredSlot": "Today, 4:00 PM - 6:00 PM"
}
```

---

## 5. Project Structure

```text
chatbot-assistant/
├── end_to_end_flow.md
├── backend/
│   ├── pom.xml
│   ├── .env.example
│   └── src/
│       ├── main/java/com/revora/lens/
│       │   ├── RevoraLensApplication.java
│       │   ├── config/ (RevoraProperties, WebConfig)
│       │   ├── controller/ (RevoraLensController, GlobalExceptionHandler)
│       │   ├── dto/ (ServiceItem, ImageAnalysisResponse, VisionClassificationResult, LensChat*, Booking*)
│       │   └── service/ (ServiceCatalogService, GeminiVisionService, LensAnalysisService, LensChatService, BookingService)
│       ├── main/resources/application.yml
│       └── test/java/com/revora/lens/RevoraLensControllerTest.java
└── frontend/
    ├── package.json
    ├── vite.config.js
    └── src/
        ├── api/lensApi.js
        ├── components/ (RevoraLensSection.jsx, CameraModal.jsx)
        ├── pages/ (HomePage.jsx, ServiceDetailPage.jsx)
        └── App.jsx
```

---

## 6. How to Run Locally

### Step 1: Start the Spring Boot Backend (Port 8080)
```bash
cd backend
export GEMINI_API_KEY="your-google-ai-studio-key"   # Optional: runs LOCAL_FALLBACK if omitted
mvn spring-boot:run
```

### Step 2: Start the React Frontend (Port 5173)
```bash
cd frontend
npm install
npm run dev
```
Open `http://localhost:5173` in your browser.

---

## 7. Integrating into the Live `therevora.in` Website

1. Drop `RevoraLensSection.jsx` + `CameraModal.jsx` + `lensApi.js` directly into your live React codebase on `therevora.in`.
2. Point `VITE_API_BASE_URL` to your deployed Spring Boot URL (e.g., `https://api.therevora.in/api/v1`) and add `https://therevora.in` in `CORS_ALLOWED_ORIGINS`.
3. Update `ServiceCatalogService.java` `redirectPath` / `externalUrl` values to match your exact live route URLs (e.g., `/services/plumbing` or `/book/plumbing`).
4. Set `REVORA_REDIRECT_MODE=internal` when embedded inside the `therevora.in` SPA so `navigate(redirectPath)` transitions seamlessly without reloading the page.

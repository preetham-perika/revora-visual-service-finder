# THE REVORA — Visual Service Finder (Revora Lens) End-to-End Flow

Complete architecture, API specification, edge-case response behavior, and integration guide for **Revora Lens** — a visual home-problem analyzer and service router built for **THE REVORA (Home Services in Hyderabad)**.

- **Backend Build Tool:** Apache Maven (`backend/pom.xml`, Java 21 + Spring Boot 3.4.0)
- **Frontend Build Tool:** Vite + npm (`frontend/package.json`, React 18 + Tailwind CSS 4)

---

## 1. High-Level Architecture

```
┌────────────────────────────────────────────────────────────────────────────┐
│                        Frontend (React + Vite + Tailwind)                  │
│                                                                            │
│  RevoraLensSection                                                         │
│   ├─ Upload a Photo / Take a Photo (WebRTC Camera Modal)                   │
│   ├─ Google Lens Scan Animation                                            │
│   ├─ Dedicated Outcome Cards (Match, Blurry, Unrelated, Multiple,          │
│   │  Unsupported, Low Confidence Q&A, Dangerous Alert, AI Failure)         │
│   └─ 15s Auto-Redirect (ONLY on verified MATCHED & non-dangerous issues)   │
└───────────────────────────────────┬────────────────────────────────────────┘
                                    │ HTTP / Multipart / JSON (/api/v1/*)
                                    ▼
┌────────────────────────────────────────────────────────────────────────────┐
│                     Backend (Java 21 + Spring Boot 3.4)                    │
│                                                                            │
│  RevoraLensController (/api/v1)                                            │
│   ├─ POST /lens/analyze   -> LensAnalysisService -> GeminiVisionService    │
│   ├─ POST /lens/text-match-> Voice / text matching with identical guardrails│
│   ├─ POST /lens/chat      -> LensChatService                               │
│   ├─ GET  /services/{slug}-> ServiceCatalogService (11 Revora Services)    │
│   └─ POST /bookings       -> BookingService                                │
└───────────────────────────────────┬────────────────────────────────────────┘
                                    │ HTTPS (Base64 inline_data + JSON Schema)
                                    ▼
┌────────────────────────────────────────────────────────────────────────────┐
│               Google Gemini Vision API (gemini-2.0-flash)                  │
│  Strictly visual pixel analysis (no filename or default-service guessing)  │
└────────────────────────────────────────────────────────────────────────────┘
```

---

## 2. Visual Analysis Decision & Edge-Case Table

Every image uploaded to `POST /api/v1/lens/analyze` is evaluated strictly from visual content (`confidence >= 0.65` required for `MATCHED`). Filename guessing and silent fallback to default services are disabled.

| Status (`AnalysisStatus`) | Trigger Condition | Auto-Redirect | Customer-Facing Message |
| :--- | :--- | :---: | :--- |
| `MATCHED` | Single clear home issue matching REVORA catalog (`confidence >= 0.65`) | Yes (15s) | `"We found the right REVORA service for your issue."` |
| `UNRELATED_IMAGE` | Selfie, food, pet, vehicle, document, or non-home scene | No | `"This image doesn't appear to show a home maintenance or care-related issue. Please upload a relevant image."` |
| `UNRELATED_INPUT` | Spoken/typed greeting, food order, weather, or non-home query | No | `"This doesn't appear to be a home maintenance or care-related request. Please describe a home issue or upload a photo."` |
| `BLURRY_IMAGE` | Out-of-focus, dark, overexposed, or obstructed image | No | `"We couldn't clearly identify the issue. Please upload a clearer picture with adequate lighting."` |
| `MULTIPLE_ISSUES` | 2+ distinct problems in one photo | No | `"We've detected multiple possible issues. Please upload a separate picture of each issue for better assistance."` |
| `UNSUPPORTED_SERVICE` | Valid repair/issue outside REVORA's 11-service catalog | No | `"We've identified a possible issue, but REVORA does not currently provide this service."` |
| `LOW_CONFIDENCE` | Ambiguous image or `confidence < 0.65` | No | `"We need a little more information to identify the issue. Please answer the following questions."` |
| `DANGEROUS_ISSUE` | Exposed live wires, gas leak, flooding near electricals, etc. | No | `"This issue may require urgent professional attention. Please avoid attempting repairs yourself."` |
| `AI_FAILURE` (`503`) | `GEMINI_API_KEY` missing or Gemini API error/timeout | No | `"We're temporarily unable to analyse your image. Please try again or browse our services manually."` |

---

## 3. End-to-End Sequence Diagram

```mermaid
sequenceDiagram
    actor User as Homeowner (Hyderabad)
    participant UI as RevoraLensSection (React)
    participant API as RevoraLensController (Spring Boot)
    participant Lens as LensAnalysisService
    participant Gemini as GeminiVisionService

    User->>UI: Uploads or captures a photo
    UI->>API: POST /api/v1/lens/analyze (multipart image + optional hint)
    API->>Lens: analyze(image, hint)
    Lens->>Gemini: analyzeImage(bytes, mimeType, hint)
    alt Gemini API unavailable or unconfigured
        Gemini-->>API: VisionServiceUnavailableException
        API-->>UI: 503 Service Unavailable (status=AI_FAILURE)
    else Gemini Vision succeeds
        Gemini-->>Lens: VisionClassificationResult
        Lens-->>API: 200 OK (status=MATCHED | UNRELATED_IMAGE | BLURRY_IMAGE | MULTIPLE_ISSUES | UNSUPPORTED_SERVICE | LOW_CONFIDENCE | DANGEROUS_ISSUE)
        API-->>UI: ImageAnalysisResponse JSON
        alt status == MATCHED and !dangerous
            UI->>User: 15s auto-redirect -> /services/{slug}?analysisId=...
        else status == LOW_CONFIDENCE
            UI->>User: Opens inline assistant with clarifying questions
        else Other non-matched / dangerous status
            UI->>User: Displays exact customer-facing alert & safe next actions
        end
    end
```

---

## 4. Service Catalog Mapping (THE REVORA Hyderabad)

| Slug | Pillar | Service Name | Starting Price |
| :--- | :--- | :--- | :---: |
| `plumbing` | FIX | Plumbing & Leak Repair | ₹299 |
| `electrical` | FIX | Electrical Repairs & Fixtures | ₹249 |
| `ac-care` | FIX | AC Care & Power-Jet Service | ₹599 |
| `carpentry` | FIX | Carpentry & Hardware Fix | ₹299 |
| `home-appliances` | FIX | Home Appliance Repair | ₹349 |
| `bathroom-care` | CLEAN | Bathroom Care & Descaling | ₹499 |
| `deep-cleaning` | CLEAN | Deep Cleaning (Home, Kitchen & Sofa) | ₹999 |
| `revora-shield` | CARE | Revora Shield (Preventive & Damp Check) | ₹599 |
| `tech-care` | CARE | Tech Care & Smart Home Setup | ₹449 |
| `aqua-care` | CARE | Aqua Care (Aquarium Maintenance) | ₹699 |
| `revora-trust` | CARE | Revora Trust (Vacant Home Care) | ₹1,499 |
| `pet-care` | CARE | Pet Care & At-Home Grooming | ₹1,199 |
| `senior-safety` | CARE | Senior Safety & Home Retrofitting | ₹799 |
| `home-passport` | CARE | Home Passport (Home Asset Log) | ₹999 |
| `home-care-plans` | CARE | Home Care Lite & Plus Plans | ₹549 |

---

## 5. Run & Verify Locally

### Backend (Maven — Port 8080)
```bash
cd /home/hruday/github/revora-visual-service-finder/backend
export GEMINI_API_KEY="your-google-ai-studio-key"
mvn test
mvn spring-boot:run
```

### Frontend (Vite + npm — Port 5173)
```bash
cd /home/hruday/github/revora-visual-service-finder/frontend
npm install
npm run build
npm run dev
```

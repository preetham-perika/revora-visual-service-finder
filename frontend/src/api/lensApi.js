const API_BASE = import.meta.env.VITE_API_BASE_URL || '/api/v1';

const ANALYSIS_TIMEOUT_MS = 20000;
const HEALTH_TIMEOUT_MS = 4000;

const TECHNICAL_TIMEOUT_MESSAGE =
  "We're temporarily unable to analyse your image. Please try again or browse our services manually.";

const MAINTENANCE_MESSAGE =
  'Our service is temporarily under maintenance. Please try again shortly or browse our services directly.';

async function fetchWithTimeout(url, options = {}, timeoutMs = ANALYSIS_TIMEOUT_MS) {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(url, { ...options, signal: controller.signal });
  } finally {
    clearTimeout(timer);
  }
}

async function handleResponse(res) {
  const data = await res.json().catch(() => null);
  if (!res.ok) {
    if (res.status >= 500) {
      throw new Error(MAINTENANCE_MESSAGE);
    }
    throw new Error(data?.message || data?.customerMessage || 'Unable to complete your request. Please try again.');
  }
  return data ?? {};
}

async function postAnalysisRequest(url, options, fallbackFailureMessage) {
  try {
    const res = await fetchWithTimeout(url, options, ANALYSIS_TIMEOUT_MS);
    const data = await res.json().catch(() => null);

    // 503 AI_FAILURE returns a structured ImageAnalysisResponse payload from Spring Boot
    if (res.status === 503 && data?.status === 'AI_FAILURE') {
      return data;
    }
    // Proxy 500/502/504 or backend down -> friendly technical/maintenance notice
    if (res.status >= 500 || !data) {
      return {
        status: 'AI_FAILURE',
        backendDown: true,
        customerMessage: TECHNICAL_TIMEOUT_MESSAGE,
      };
    }
    if (!res.ok) {
      throw new Error(data?.message || data?.customerMessage || 'Unable to process your request. Please try again.');
    }
    return data;
  } catch (err) {
    if (err?.name === 'AbortError' || err instanceof TypeError) {
      return {
        status: 'AI_FAILURE',
        backendDown: true,
        customerMessage: fallbackFailureMessage || TECHNICAL_TIMEOUT_MESSAGE,
      };
    }
    throw err;
  }
}

export async function fetchHealth() {
  try {
    const res = await fetchWithTimeout(`${API_BASE}/health`, {}, HEALTH_TIMEOUT_MS);
    if (!res.ok) {
      return { up: false };
    }
    const data = await res.json().catch(() => null);
    return { up: data?.status === 'UP', ...(data || {}) };
  } catch {
    return { up: false };
  }
}

export async function fetchServices() {
  const res = await fetchWithTimeout(`${API_BASE}/services`, {}, HEALTH_TIMEOUT_MS);
  return handleResponse(res);
}

export async function fetchServiceBySlug(slug) {
  const res = await fetchWithTimeout(`${API_BASE}/services/${encodeURIComponent(slug)}`, {}, HEALTH_TIMEOUT_MS);
  return handleResponse(res);
}

export async function fetchAnalysisById(analysisId) {
  const res = await fetchWithTimeout(`${API_BASE}/lens/analysis/${encodeURIComponent(analysisId)}`, {}, HEALTH_TIMEOUT_MS);
  return handleResponse(res);
}

export async function analyzeProblemImage(file, hint = '') {
  const formData = new FormData();
  formData.append('image', file);
  if (hint && hint.trim()) {
    formData.append('hint', hint.trim());
  }

  return postAnalysisRequest(
    `${API_BASE}/lens/analyze`,
    {
      method: 'POST',
      body: formData,
    },
    TECHNICAL_TIMEOUT_MESSAGE
  );
}

export async function analyzeProblemText(query) {
  return postAnalysisRequest(
    `${API_BASE}/lens/text-match`,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ query: (query || '').trim() }),
    },
    TECHNICAL_TIMEOUT_MESSAGE
  );
}

export async function sendLensChatMessage({ analysisId, currentServiceSlug, message }) {
  try {
    const res = await fetchWithTimeout(
      `${API_BASE}/lens/chat`,
      {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ analysisId, currentServiceSlug, message }),
      },
      ANALYSIS_TIMEOUT_MS
    );
    return await handleResponse(res);
  } catch (err) {
    if (err?.name === 'AbortError' || err instanceof TypeError) {
      throw new Error(MAINTENANCE_MESSAGE);
    }
    throw err;
  }
}

export async function createServiceBooking(payload) {
  try {
    const res = await fetchWithTimeout(
      `${API_BASE}/bookings`,
      {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(payload),
      },
      ANALYSIS_TIMEOUT_MS
    );
    return await handleResponse(res);
  } catch (err) {
    if (err?.name === 'AbortError' || err instanceof TypeError) {
      throw new Error(MAINTENANCE_MESSAGE);
    }
    throw err;
  }
}

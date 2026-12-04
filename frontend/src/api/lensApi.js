const API_BASE = import.meta.env.VITE_API_BASE_URL || '/api/v1';

async function handleResponse(res) {
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    throw new Error(data.message || `Request failed (${res.status})`);
  }
  return data;
}

async function postAnalysisRequest(url, options, fallbackFailureMessage) {
  try {
    const res = await fetch(url, options);
    const data = await res.json().catch(() => null);

    // 503 AI_FAILURE returns a structured ImageAnalysisResponse payload for the UI
    if (res.status === 503 && data?.status === 'AI_FAILURE') {
      return data;
    }
    if (!res.ok) {
      throw new Error(data?.message || data?.customerMessage || `Request failed (${res.status})`);
    }
    return data;
  } catch (err) {
    if (err instanceof TypeError) {
      return {
        status: 'AI_FAILURE',
        customerMessage: fallbackFailureMessage,
      };
    }
    throw err;
  }
}

export async function fetchHealth() {
  const res = await fetch(`${API_BASE}/health`);
  return handleResponse(res);
}

export async function fetchServices() {
  const res = await fetch(`${API_BASE}/services`);
  return handleResponse(res);
}

export async function fetchServiceBySlug(slug) {
  const res = await fetch(`${API_BASE}/services/${encodeURIComponent(slug)}`);
  return handleResponse(res);
}

export async function fetchAnalysisById(analysisId) {
  const res = await fetch(`${API_BASE}/lens/analysis/${encodeURIComponent(analysisId)}`);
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
    "We're temporarily unable to analyse your image. Please try again or browse our services manually."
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
    "We're temporarily unable to analyse your request right now. Please try again or browse our services manually."
  );
}

export async function sendLensChatMessage({ analysisId, currentServiceSlug, message }) {
  const res = await fetch(`${API_BASE}/lens/chat`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ analysisId, currentServiceSlug, message }),
  });
  return handleResponse(res);
}

export async function createServiceBooking(payload) {
  const res = await fetch(`${API_BASE}/bookings`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(payload),
  });
  return handleResponse(res);
}

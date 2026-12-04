const API_BASE = import.meta.env.VITE_API_BASE_URL || '/api/v1';

const MAINTENANCE_MESSAGE =
  'Our service is temporarily under maintenance. Please try again shortly or browse our services directly.';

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
    const res = await fetch(url, options);
    const data = await res.json().catch(() => null);

    // 503 AI_FAILURE returns a structured ImageAnalysisResponse payload from Spring Boot
    if (res.status === 503 && data?.status === 'AI_FAILURE') {
      return data;
    }
    // Proxy 500/502/504 or backend down -> friendly maintenance notice instead of raw HTTP 500
    if (res.status >= 500 || !data) {
      return {
        status: 'AI_FAILURE',
        backendDown: true,
        customerMessage: MAINTENANCE_MESSAGE,
      };
    }
    if (!res.ok) {
      throw new Error(data?.message || data?.customerMessage || 'Unable to process your request. Please try again.');
    }
    return data;
  } catch (err) {
    if (err instanceof TypeError) {
      return {
        status: 'AI_FAILURE',
        backendDown: true,
        customerMessage: fallbackFailureMessage || MAINTENANCE_MESSAGE,
      };
    }
    throw err;
  }
}

export async function fetchHealth() {
  try {
    const res = await fetch(`${API_BASE}/health`);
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
    MAINTENANCE_MESSAGE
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
    MAINTENANCE_MESSAGE
  );
}

export async function sendLensChatMessage({ analysisId, currentServiceSlug, message }) {
  try {
    const res = await fetch(`${API_BASE}/lens/chat`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ analysisId, currentServiceSlug, message }),
    });
    return await handleResponse(res);
  } catch (err) {
    if (err instanceof TypeError) {
      throw new Error(MAINTENANCE_MESSAGE);
    }
    throw err;
  }
}

export async function createServiceBooking(payload) {
  try {
    const res = await fetch(`${API_BASE}/bookings`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload),
    });
    return await handleResponse(res);
  } catch (err) {
    if (err instanceof TypeError) {
      throw new Error(MAINTENANCE_MESSAGE);
    }
    throw err;
  }
}

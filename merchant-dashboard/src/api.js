import { useEffect, useState } from 'react';

const base = (import.meta.env.VITE_API_BASE_URL || '').replace(/\/+$/, '');
const transient = new Set([502, 503, 504]);

class ApiError extends Error {
  constructor(status) {
    super(`PayFlow API returned ${status}`);
    this.status = status;
  }
}

export async function request(path, key, signal) {
  const options = {
    cache: 'no-store',
    headers: key ? { Authorization: `Bearer ${key}` } : {},
    signal,
  };
  for (let attempt = 0; attempt < 3; attempt += 1) {
    try {
      const response = await fetch(base + path, options);
      if (!response.ok) throw new ApiError(response.status);
      return await response.json();
    } catch (error) {
      const retry = error instanceof TypeError || transient.has(error.status);
      if (signal.aborted || !retry || attempt === 2) throw error;
      await new Promise((resolve) => setTimeout(resolve, 300 * (attempt + 1)));
      signal.throwIfAborted();
    }
  }
}

export function useApi(path, key) {
  const [revision, setRevision] = useState(0);
  const [result, setResult] = useState({});
  useEffect(() => {
    if (!path) return undefined;
    const controller = new AbortController();
    request(path, key, controller.signal).then(
      (data) => {
        if (!controller.signal.aborted) setResult({ path, key, revision, data });
      },
      (error) => {
        if (!controller.signal.aborted) setResult({ path, key, revision, error });
      },
    );
    return () => controller.abort();
  }, [path, key, revision]);

  const current = result.path === path && result.key === key && result.revision === revision;
  return {
    ...(current ? result : {}),
    pending: Boolean(path && !current),
    retry: () => setRevision((value) => value + 1),
  };
}

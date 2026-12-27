const CLIENT_HEADER = { "X-Devpulse-Client": "workbench" };

async function decode<T>(response: Response): Promise<T> {
  if (!response.ok) {
    const body = (await response.json().catch(() => null)) as
      | { error?: { message?: string } }
      | null;
    throw new Error(body?.error?.message || `请求失败（${response.status}）`);
  }
  if (response.status === 204) return null as T;
  if (response.status === 202) {
    const text = await response.text();
    return (text ? JSON.parse(text) : null) as T;
  }
  return (await response.json()) as T;
}

export async function apiGet<T>(path: string): Promise<T> {
  return decode<T>(
    await fetch(path, {
      credentials: "same-origin",
      headers: CLIENT_HEADER,
    }),
  );
}

export async function apiPost<T>(path: string, body: unknown): Promise<T> {
  return decode<T>(
    await fetch(path, {
      method: "POST",
      credentials: "same-origin",
      headers: { ...CLIENT_HEADER, "Content-Type": "application/json" },
      body: JSON.stringify(body),
    }),
  );
}

export function fetcher<T>(path: string): Promise<T> {
  return apiGet<T>(path);
}

export function encode(value: string) {
  return encodeURIComponent(value);
}

export function readCookie(name: string): string | null {
  if (typeof document === 'undefined') {
    return null;
  }

  const prefix = `${encodeURIComponent(name)}=`;
  const item = document.cookie
    .split('; ')
    .find(value => value.startsWith(prefix));

  return item ? decodeURIComponent(item.slice(prefix.length)) : null;
}

export function readCsrfToken(): string | null {
  return readCookie('csrf_token');
}
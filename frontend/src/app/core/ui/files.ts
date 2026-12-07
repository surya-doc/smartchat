import { apiUrl } from '../api/api-url';

/** Signed file URLs from the API are relative ("/api/files/..."); in production the API is elsewhere. */
export function fileUrl(path: string | null | undefined): string | null {
  return path ? apiUrl(path) : null;
}

/** 1536 -> "1.5 KB", 2_400_000 -> "2.3 MB". */
export function formatBytes(bytes: number): string {
  if (bytes < 1024) {
    return `${bytes} B`;
  }
  const units = ['KB', 'MB', 'GB'];
  let value = bytes / 1024;
  let unit = 0;
  while (value >= 1024 && unit < units.length - 1) {
    value /= 1024;
    unit++;
  }
  return `${value >= 10 ? Math.round(value) : Math.round(value * 10) / 10} ${units[unit]}`;
}

/** A Material Symbols icon name for a file type. */
export function fileIcon(contentType: string): string {
  if (contentType.startsWith('image/')) {
    return 'image';
  }
  if (contentType === 'application/pdf') {
    return 'picture_as_pdf';
  }
  if (contentType.includes('spreadsheet') || contentType === 'text/csv') {
    return 'table_chart';
  }
  if (contentType.includes('presentation')) {
    return 'slideshow';
  }
  if (contentType.includes('wordprocessing') || contentType.startsWith('text/')) {
    return 'description';
  }
  if (contentType === 'application/zip') {
    return 'folder_zip';
  }
  return 'draft';
}

/** ₹199.00 from 19900 paise (any ISO currency). */
export function formatMoney(amountMinor: number, currency: string): string {
  return new Intl.NumberFormat('en-IN', { style: 'currency', currency }).format(amountMinor / 100);
}

import { fileIcon, formatBytes, formatMoney } from './files';

describe('formatBytes', () => {
  it('uses the largest sensible unit', () => {
    expect(formatBytes(512)).toBe('512 B');
    expect(formatBytes(1536)).toBe('1.5 KB');
    expect(formatBytes(5 * 1024 * 1024)).toBe('5 MB');
    expect(formatBytes(25 * 1024 * 1024)).toBe('25 MB');
  });
});

describe('fileIcon', () => {
  it('picks an icon by type', () => {
    expect(fileIcon('image/png')).toBe('image');
    expect(fileIcon('application/pdf')).toBe('picture_as_pdf');
    expect(fileIcon('application/zip')).toBe('folder_zip');
    expect(fileIcon('application/octet-stream')).toBe('draft');
  });
});

describe('formatMoney', () => {
  it('turns paise into rupees', () => {
    expect(formatMoney(19900, 'INR')).toBe('₹199.00');
  });
});

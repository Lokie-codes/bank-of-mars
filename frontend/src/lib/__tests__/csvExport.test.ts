import { describe, expect, it } from 'vitest';
import { buildCsv, escapeCsvCell } from '../csvExport';

describe('csvExport', () => {
  it('neutralizes spreadsheet formula injection prefixes', () => {
    expect(escapeCsvCell('=CMD|calc')).toBe("'=CMD|calc");
    expect(escapeCsvCell('+1+1')).toBe("'+1+1");
    expect(escapeCsvCell('-100')).toBe("'-100");
    expect(escapeCsvCell('@SUM(A1)')).toBe("'@SUM(A1)");
  });

  it('quotes cells containing commas or quotes per RFC 4180', () => {
    expect(escapeCsvCell('Ares, "Habitat"')).toBe('"Ares, ""Habitat"""');
  });

  it('builds CRLF-delimited CSV output', () => {
    const out = buildCsv(['Seq', 'Amount'], [[1, '12.50']]);
    expect(out).toBe('Seq,Amount\r\n1,12.50\r\n');
  });
});

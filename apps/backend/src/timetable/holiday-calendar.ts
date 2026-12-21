import { Injectable, Logger } from '@nestjs/common';

// Published Korean calendar data, bundled so the feature works without credentials.
// Source: https://astro.kasi.re.kr/kor/life/post/calendarData?search_year=2026
// https://astro.kasi.re.kr/kor/life/post/calendarData?search_year=2027
// 2027 official announcement (includes the newly designated Labor and Constitution Days):
// https://www.kasa.go.kr/prog/plcyBrf/brief/kor/sub01_01_04/view.do?plcyBrfNo=431
const bundled: Record<number, string[]> = {
  2026: ['01-01', '02-16', '02-17', '02-18', '03-01', '03-02', '05-01', '05-05',
    '05-24', '05-25', '06-03', '06-06', '07-17', '08-15', '08-17', '09-24',
    '09-25', '09-26', '10-03', '10-05', '10-09', '12-25'],
  2027: ['01-01', '02-06', '02-07', '02-08', '02-09', '03-01', '05-01', '05-03',
    '05-05', '05-13', '06-06', '07-17', '07-19', '08-15', '08-16', '09-14',
    '09-15', '09-16', '10-03', '10-04', '10-09', '10-11', '12-25', '12-27'],
};

export function isDateKey(value: unknown): value is string {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const date = new Date(value + 'T00:00:00.000Z');
  return !Number.isNaN(date.getTime()) && date.toISOString().slice(0, 10) === value;
}

export function bundledDates(year: number): string[] | undefined {
  return bundled[year]?.map(date => `${year}-${date}`);
}

type CalendarResult = { holidayDates: string[]; holidayYears: number[] };
type CachedYear = { dates: string[] | undefined; expiresAt: number };

@Injectable()
export class HolidayCalendar {
  private readonly logger = new Logger(HolidayCalendar.name);
  private readonly cache = new Map<number, CachedYear>();
  private readonly pending = new Map<number, Promise<string[] | undefined>>();

  // Fetch current + adjacent years because clients use their device's local date.
  async get(now = new Date()): Promise<CalendarResult> {
    const year = Number(new Intl.DateTimeFormat('en-US', { year: 'numeric', timeZone: 'Asia/Seoul' }).format(now));
    const years = [year - 1, year, year + 1];
    const results = await Promise.all(years.map(y => this.forYear(y)));
    return {
      holidayDates: results.flatMap(dates => dates ?? []).sort(),
      holidayYears: years.filter((_, i) => results[i] !== undefined),
    };
  }

  private async forYear(year: number): Promise<string[] | undefined> {
    const key = process.env.KASI_HOLIDAY_SERVICE_KEY;
    if (!key) return bundledDates(year);
    const old = this.cache.get(year);
    if (old && old.expiresAt > Date.now()) return old.dates;
    const existing = this.pending.get(year);
    if (existing) return existing;
    const request = this.fetchYear(year, key).then(dates => {
      this.cache.set(year, { dates, expiresAt: Date.now() + 6 * 60 * 60 * 1000 });
      return dates;
    }).catch(() => {
      // Keep the last valid snapshot on transient errors; never overwrite with an empty result.
      const dates = old?.dates ?? bundledDates(year);
      this.cache.set(year, { dates, expiresAt: Date.now() + 15 * 60 * 1000 });
      this.logger.warn(`Could not refresh Korean holidays for ${year}; using cached/bundled data if available.`);
      return dates;
    }).finally(() => this.pending.delete(year));
    this.pending.set(year, request);
    return request;
  }

  private async fetchYear(year: number, serviceKey: string): Promise<string[]> {
    const url = new URL('https://apis.data.go.kr/B090041/openapi/service/SpcdeInfoService/getRestDeInfo');
    url.search = new URLSearchParams({ serviceKey, solYear: String(year), numOfRows: '100', pageNo: '1', _type: 'json' }).toString();
    const response = await fetch(url, { signal: AbortSignal.timeout(4000) });
    if (!response.ok) throw new Error('Holiday API failed');
    return parseHolidayResponse(await response.json(), year);
  }
}

/** Reject partial/malformed results, and only keep days marked as public holidays. */
export function parseHolidayResponse(payload: any, year: number): string[] {
  const response = payload?.response;
  const body = response?.body;
  const items = body?.items?.item;
  const list = Array.isArray(items) ? items : items && typeof items === 'object' ? [items] : [];
  const total = Number(body?.totalCount);
  if (String(response?.header?.resultCode) !== '00' || !Number.isInteger(total) || total <= 0 || total !== list.length) {
    throw new Error('Incomplete holiday response');
  }
  const dates: string[] = [];
  for (const item of list) {
    const raw = String(item?.locdate ?? '');
    const date = `${raw.slice(0, 4)}-${raw.slice(4, 6)}-${raw.slice(6, 8)}`;
    if (!/^\d{8}$/.test(raw) || !isDateKey(date) || !date.startsWith(String(year)) || !['Y', 'N'].includes(item?.isHoliday)) {
      throw new Error('Invalid holiday record');
    }
    if (item.isHoliday === 'Y') dates.push(date);
  }
  if (!dates.includes(`${year}-01-01`) || !dates.includes(`${year}-12-25`)) throw new Error('Incomplete holiday year');
  return [...new Set(dates)].sort();
}

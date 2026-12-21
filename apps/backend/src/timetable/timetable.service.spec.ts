import { BadRequestException, ConflictException } from '@nestjs/common';
import type { PrismaService } from 'src/prisma.service';
import { HolidayCalendar, bundledDates, parseHolidayResponse } from './holiday-calendar';
import { TimetableService, validate, validateHolidayOverrides } from './timetable.service';

const entry = { id: 'work', title: '업무', start: '09:00', end: '10:00', color: '#64748b', notify: true };

describe('timetable holiday configuration', () => {
  const oldRow = { entries: [entry], holidayEntries: [], holidayOverrides: [], revision: 1, updatedAt: new Date() };
  const calendar = { get: jest.fn().mockResolvedValue({ holidayDates: ['2026-12-25'], holidayYears: [2026] }) };
  const prisma = { timetable: { findUnique: jest.fn(), create: jest.fn(), updateMany: jest.fn() } };
  const service = new TimetableService(prisma as unknown as PrismaService, calendar as unknown as HolidayCalendar);
  beforeEach(() => {
    jest.clearAllMocks();
    prisma.timetable.findUnique.mockResolvedValue(oldRow);
    prisma.timetable.updateMany.mockResolvedValue({ count: 1 });
  });

  it('keeps existing entries on weekdays and a new holiday timetable empty', async () => {
    const snapshot = await service.get(1);
    expect(snapshot.entries).toEqual([entry]);
    expect(snapshot.holidayEntries).toEqual([]);
    expect(snapshot.holidayDates).toContain('2026-12-25');
  });
  it('allows overlapping times across different timetable types, but not within one', async () => {
    await service.save(1, [entry], 1, [{ ...entry, title: '휴식' }], ['2026-12-23']);
    expect(prisma.timetable.updateMany).toHaveBeenCalledWith({
      where: { userId: 1, revision: 1 },
      data: { entries: [entry], holidayEntries: [{ ...entry, title: '휴식' }], holidayOverrides: ['2026-12-23'], revision: { increment: 1 } },
    });
    expect(() => validate([entry, { ...entry, id: 'overlap' }])).toThrow(BadRequestException);
  });
  it('does not delete holiday settings when an older web client saves weekdays', async () => {
    await service.save(1, [entry], 1);
    expect(prisma.timetable.updateMany.mock.calls[0][0].data).not.toHaveProperty('holidayEntries');
    expect(prisma.timetable.updateMany.mock.calls[0][0].data).not.toHaveProperty('holidayOverrides');
  });
  it('rejects concurrent revisions and malformed dates', async () => {
    prisma.timetable.updateMany.mockResolvedValue({ count: 0 });
    await expect(service.save(1, [entry], 1, [])).rejects.toBeInstanceOf(ConflictException);
    expect(() => validateHolidayOverrides(['2027-02-30'])).toThrow(BadRequestException);
    expect(validateHolidayOverrides(['2027-01-01', '2027-01-01'])).toEqual(['2027-01-01']);
  });
  it('saves both templates for a new user', async () => {
    await service.save(1, [entry], 0, [], []);
    expect(prisma.timetable.create).toHaveBeenCalledWith({ data: { userId: 1, entries: [entry], holidayEntries: [], holidayOverrides: [] } });
  });
});

describe('Korean holiday data', () => {
  const official = (items: Array<{ locdate: number; isHoliday: string }>) => ({
    response: { header: { resultCode: '00' }, body: { totalCount: items.length, items: { item: items } } },
  });
  it('includes substitute holidays, lunar holidays and newly designated holidays in the bundled dates', () => {
    expect(bundledDates(2026)).toContain('2026-06-03');
    expect(bundledDates(2027)).toEqual(expect.arrayContaining(['2027-02-09', '2027-05-03', '2027-07-19', '2027-09-15', '2027-12-27']));
    expect(bundledDates(2028)).toBeUndefined();
  });
  it('includes only public holidays and rejects truncated or invalid responses', () => {
    const payload = official([
      { locdate: 20270101, isHoliday: 'Y' }, { locdate: 20271225, isHoliday: 'Y' }, { locdate: 20270508, isHoliday: 'N' },
    ]);
    expect(parseHolidayResponse(payload, 2027)).toEqual(['2027-01-01', '2027-12-25']);
    payload.response.body.totalCount++;
    expect(() => parseHolidayResponse(payload, 2027)).toThrow();
    expect(() => parseHolidayResponse(official([{ locdate: 20270230, isHoliday: 'Y' }]), 2027)).toThrow();
  });
  it('does not claim that an unbundled year is covered when no API key is configured', async () => {
    const previous = process.env.KASI_HOLIDAY_SERVICE_KEY;
    delete process.env.KASI_HOLIDAY_SERVICE_KEY;
    try {
      expect((await new HolidayCalendar().get(new Date('2027-12-21T00:00:00Z'))).holidayYears).toEqual([2026, 2027]);
    } finally {
      if (previous !== undefined) process.env.KASI_HOLIDAY_SERVICE_KEY = previous;
    }
  });
});

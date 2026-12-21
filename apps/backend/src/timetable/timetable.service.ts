import {
  BadRequestException,
  ConflictException,
  Injectable,
} from '@nestjs/common';
import { Prisma } from '@prisma/client';
import { PrismaService } from 'src/prisma.service';
import { HolidayCalendar, isDateKey } from './holiday-calendar';

type Entry = {
  id: string;
  title: string;
  start: string;
  end: string;
  color: string;
  notify: boolean;
};
const COLORS = new Set([
  '#64748b', '#f59e0b', '#38bdf8', '#34d399', '#a78bfa',
  '#fb7185', '#f97316', '#2dd4bf', '#818cf8',
]);
const MINUTE = /^([01]\d|2[0-3]):[0-5]\d$/;
function minute(value: string) {
  const [h, m] = value.split(':').map(Number);
  return h * 60 + m;
}
export function validate(entries: unknown): Entry[] {
  if (!Array.isArray(entries) || entries.length > 48) {
    throw new BadRequestException('시간표는 최대 48개 항목까지 등록할 수 있습니다.');
  }
  const ids = new Set<string>();
  const normalized = entries.map((item: unknown) => {
    if (!item || typeof item !== 'object') throw new BadRequestException('시간표 항목이 올바르지 않습니다.');
    const value = item as Record<string, unknown>;
    if (typeof value.id !== 'string' || !/^[a-zA-Z0-9_-]{1,80}$/.test(value.id) || ids.has(value.id))
      throw new BadRequestException('시간표 항목 ID가 올바르지 않습니다.');
    ids.add(value.id);
    if (typeof value.title !== 'string' || !value.title.trim() || value.title.trim().length > 80)
      throw new BadRequestException('업무 이름은 1~80자로 입력해 주세요.');
    if (typeof value.start !== 'string' || !MINUTE.test(value.start) ||
        typeof value.end !== 'string' || (value.end !== '24:00' && !MINUTE.test(value.end)) ||
        minute(value.end) <= minute(value.start))
      throw new BadRequestException('시간은 00:00~24:00 범위이며 종료 시각이 시작 시각보다 늦어야 합니다.');
    if (typeof value.color !== 'string' || !COLORS.has(value.color))
      throw new BadRequestException('지원하지 않는 색상입니다.');
    if (typeof value.notify !== 'boolean') throw new BadRequestException('알림 설정이 올바르지 않습니다.');
    return { id: value.id, title: value.title.trim(), start: value.start, end: value.end, color: value.color, notify: value.notify };
  }).sort((a, b) => minute(a.start) - minute(b.start));
  for (let i = 1; i < normalized.length; i++) {
    if (minute(normalized[i].start) < minute(normalized[i - 1].end))
      throw new BadRequestException('시간표 항목은 서로 겹칠 수 없습니다.');
  }
  return normalized;
}

export function validateHolidayOverrides(input: unknown): string[] {
  if (!Array.isArray(input) || input.length > 366 || !input.every(isDateKey)) {
    throw new BadRequestException('직접 지정할 휴일은 유효한 날짜로 최대 366개까지 등록할 수 있습니다.');
  }
  return [...new Set(input)].sort();
}

@Injectable()
export class TimetableService {
  constructor(private readonly prisma: PrismaService, private readonly calendar: HolidayCalendar) {}

  async get(userId: number) {
    const data = await this.prisma.timetable.findUnique({ where: { userId } });
    return {
      entries: data?.entries ?? [],
      holidayEntries: data?.holidayEntries ?? [],
      holidayOverrides: data?.holidayOverrides ?? [],
      revision: data?.revision ?? 0,
      updatedAt: data?.updatedAt ?? null,
      ...await this.calendar.get(),
    };
  }

  async save(userId: number, input: unknown, expectedRevision: unknown, holidayInput?: unknown, overridesInput?: unknown) {
    const entries = validate(input);
    // Older web clients omit these fields; never erase their user's holiday plan.
    const holidayFields = {
      ...(holidayInput === undefined ? {} : { holidayEntries: validate(holidayInput) as unknown as Prisma.InputJsonValue }),
      ...(overridesInput === undefined ? {} : { holidayOverrides: validateHolidayOverrides(overridesInput) as unknown as Prisma.InputJsonValue }),
    };
    if (!Number.isSafeInteger(expectedRevision) || (expectedRevision as number) < 0)
      throw new BadRequestException('시간표 버전이 올바르지 않습니다.');
    const revision = expectedRevision as number;
    if (revision === 0) {
      try {
        await this.prisma.timetable.create({ data: { userId, entries: entries as unknown as Prisma.InputJsonValue, ...holidayFields } });
        return this.get(userId);
      } catch (error) {
        if (error instanceof Prisma.PrismaClientKnownRequestError && error.code === 'P2002')
          throw new ConflictException('시간표가 다른 기기에서 변경되었습니다. 새로고침 후 다시 시도해 주세요.');
        throw error;
      }
    }
    const updated = await this.prisma.timetable.updateMany({
      where: { userId, revision },
      data: { entries: entries as unknown as Prisma.InputJsonValue, ...holidayFields, revision: { increment: 1 } },
    });
    if (updated.count !== 1)
      throw new ConflictException('시간표가 다른 기기에서 변경되었습니다. 새로고침 후 다시 시도해 주세요.');
    return this.get(userId);
  }
}
